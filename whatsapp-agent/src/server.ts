import express from "express";
import { config, missingWhatsappConfig } from "./config.js";
import { responder, type EntradaCliente, type Notificador } from "./agent.js";
import * as conversaciones from "./conversations.js";
import {
  descargarMedia,
  enviarTexto,
  extraerMensajes,
  firmaValida,
  marcarLeido,
  type MensajeEntrante,
  type WebhookPayload,
} from "./whatsapp.js";

const faltan = missingWhatsappConfig();
if (faltan.length) {
  console.error(`Faltan variables en .env: ${faltan.join(", ")}. Copia .env.example a .env y rellénalo.`);
  process.exit(1);
}
if (!config.ownerPhone) {
  console.warn("OWNER_PHONE vacío: los avisos de citas, leads y derivaciones solo saldrán por consola.");
}

const notificarDueno: Notificador = async (texto) => {
  console.log(`[aviso al dueño] ${texto}`);
  if (!config.ownerPhone) return;
  try {
    await enviarTexto(config.ownerPhone, texto);
  } catch (err) {
    // Fuera de la ventana de 24 h WhatsApp solo permite plantillas: escribe tú al número del bot de vez en cuando.
    console.error("No se pudo avisar al dueño por WhatsApp:", (err as Error).message);
  }
};

// ---------- Cola por cliente: agrupa mensajes seguidos y responde de uno en uno ----------

const ESPERA_AGRUPAR_MS = Number(process.env.AGRUPAR_MS ?? 2500);
const pendientes = new Map<string, { entradas: EntradaCliente[]; ultimoId: string; timer?: NodeJS.Timeout }>();
const cadenas = new Map<string, Promise<void>>();
const vistos = new Set<string>();

function encolar(entrada: EntradaCliente, messageId: string): void {
  const p = pendientes.get(entrada.telefono) ?? { entradas: [], ultimoId: messageId };
  p.entradas.push(entrada);
  p.ultimoId = messageId;
  clearTimeout(p.timer);
  p.timer = setTimeout(() => {
    pendientes.delete(entrada.telefono);
    const unida: EntradaCliente = {
      telefono: entrada.telefono,
      nombrePerfil: p.entradas.at(-1)?.nombrePerfil,
      texto: p.entradas.map((e) => e.texto).filter(Boolean).join("\n"),
      imagenes: p.entradas.flatMap((e) => e.imagenes ?? []),
    };
    const anterior = cadenas.get(entrada.telefono) ?? Promise.resolve();
    const siguiente = anterior.then(() => atender(unida, p.ultimoId)).catch((e) => console.error(e));
    cadenas.set(entrada.telefono, siguiente);
  }, ESPERA_AGRUPAR_MS);
  pendientes.set(entrada.telefono, p);
}

async function atender(entrada: EntradaCliente, messageId: string): Promise<void> {
  const conv = conversaciones.obtener(entrada.telefono);
  if (conversaciones.estaDerivada(conv)) {
    console.log(`+${entrada.telefono} está con una persona; el bot no responde.`);
    return;
  }
  await marcarLeido(messageId);
  const { texto } = await responder(entrada, notificarDueno);
  await enviarTexto(entrada.telefono, texto);
  console.log(`→ +${entrada.telefono}: ${texto.slice(0, 120).replace(/\n/g, " ")}`);
}

// ---------- Traducción de cada tipo de mensaje de WhatsApp ----------

async function aEntrada(m: MensajeEntrante, nombrePerfil?: string): Promise<EntradaCliente | string | null> {
  const base = { telefono: m.from, nombrePerfil };
  switch (m.type) {
    case "text":
      return { ...base, texto: m.text?.body ?? "" };
    case "interactive":
      return { ...base, texto: m.interactive?.button_reply?.title ?? m.interactive?.list_reply?.title ?? "" };
    case "button":
      return { ...base, texto: m.button?.text ?? "" };
    case "image": {
      const img = await descargarMedia(m.image!.id);
      return { ...base, texto: m.image?.caption ?? "", imagenes: [img] };
    }
    case "document":
      return { ...base, texto: `[El cliente envió un documento: ${m.document?.filename ?? "sin nombre"}] ${m.document?.caption ?? ""}` };
    case "location":
      return {
        ...base,
        texto: `[El cliente compartió su ubicación: ${m.location?.name ?? ""} ${m.location?.address ?? ""} (${m.location?.latitude}, ${m.location?.longitude})]`,
      };
    case "audio":
      // Respuesta directa: el agente no escucha notas de voz.
      return "¡Gracias por tu audio! 🎧 Todavía no puedo escuchar notas de voz. ¿Me lo puedes escribir en un mensaje? Así te ayudo enseguida.";
    default:
      return null; // reacciones, stickers, etc.
  }
}

// ---------- Comandos del dueño (desde OWNER_PHONE) ----------

async function comandoDueno(texto: string): Promise<boolean> {
  const [cmd, arg] = texto.trim().split(/\s+/);
  const tel = (arg ?? "").replace(/\D/g, "");
  switch (cmd?.toLowerCase()) {
    case "/bot":
      await notificarDueno(conversaciones.reactivarBot(tel) ? `✅ Bot reactivado para +${tel}` : `No conozco el número ${arg}`);
      return true;
    case "/pausa":
      conversaciones.derivar(tel);
      await notificarDueno(`⏸️ Bot en pausa ${config.handoffHours} h para +${tel}`);
      return true;
    case "/reset":
      conversaciones.borrarHistorial(tel);
      await notificarDueno(`🧹 Historial borrado para +${tel}`);
      return true;
    case "/ayuda":
      await notificarDueno("Comandos:\n/bot NUMERO — reactivar el bot con un cliente\n/pausa NUMERO — silenciar el bot con un cliente\n/reset NUMERO — borrar su historial");
      return true;
    default:
      return false;
  }
}

// ---------- Servidor HTTP ----------

const app = express();
app.use(
  express.json({
    limit: "5mb",
    verify: (req, _res, buf) => {
      (req as unknown as { rawBody: Buffer }).rawBody = buf;
    },
  }),
);

app.get("/", (_req, res) => {
  res.send("Agente de WhatsApp activo ✅");
});

// Verificación inicial del webhook desde el panel de Meta.
app.get("/webhook", (req, res) => {
  if (req.query["hub.mode"] === "subscribe" && req.query["hub.verify_token"] === config.verifyToken) {
    res.status(200).send(String(req.query["hub.challenge"]));
  } else {
    res.sendStatus(403);
  }
});

app.post("/webhook", (req, res) => {
  const raw = (req as unknown as { rawBody?: Buffer }).rawBody;
  if (!raw || !firmaValida(raw, req.header("x-hub-signature-256"))) {
    res.sendStatus(401);
    return;
  }
  // Meta reintenta si tardamos: contestamos ya y procesamos después.
  res.sendStatus(200);

  for (const { mensaje, nombrePerfil } of extraerMensajes(req.body as WebhookPayload)) {
    if (vistos.has(mensaje.id)) continue;
    vistos.add(mensaje.id);
    if (vistos.size > 5000) vistos.delete(vistos.values().next().value!);

    void (async () => {
      try {
        if (mensaje.from === config.ownerPhone && mensaje.type === "text" && mensaje.text?.body.startsWith("/")) {
          if (await comandoDueno(mensaje.text.body)) return;
        }
        const entrada = await aEntrada(mensaje, nombrePerfil);
        if (entrada === null) return;
        if (typeof entrada === "string") {
          if (!conversaciones.estaDerivada(conversaciones.obtener(mensaje.from))) await enviarTexto(mensaje.from, entrada);
          return;
        }
        console.log(`← +${mensaje.from}: ${entrada.texto.slice(0, 120).replace(/\n/g, " ")}`);
        encolar(entrada, mensaje.id);
      } catch (err) {
        console.error(`Error procesando mensaje de +${mensaje.from}:`, err);
      }
    })();
  }
});

app.listen(config.port, () => {
  console.log(`Agente de WhatsApp escuchando en el puerto ${config.port} (modelo ${config.claudeModel})`);
});
