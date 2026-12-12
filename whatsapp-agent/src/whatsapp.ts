import crypto from "node:crypto";
import { config } from "./config.js";

const graph = (p: string) => `${config.graphBaseUrl}/${config.graphVersion}/${p}`;

async function graphPost(body: unknown): Promise<void> {
  const res = await fetch(graph(`${config.phoneNumberId}/messages`), {
    method: "POST",
    headers: {
      Authorization: `Bearer ${config.whatsappToken}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify(body),
  });
  if (!res.ok) {
    throw new Error(`WhatsApp API ${res.status}: ${await res.text()}`);
  }
}

/** WhatsApp corta en 4096 caracteres: partimos por párrafos para no romper frases. */
export function trocear(texto: string, max = 3800): string[] {
  const partes: string[] = [];
  let actual = "";
  for (const parrafo of texto.split(/\n{2,}/)) {
    const candidato = actual ? `${actual}\n\n${parrafo}` : parrafo;
    if (candidato.length <= max) {
      actual = candidato;
      continue;
    }
    if (actual) partes.push(actual);
    actual = parrafo;
    while (actual.length > max) {
      partes.push(actual.slice(0, max));
      actual = actual.slice(max);
    }
  }
  if (actual) partes.push(actual);
  return partes;
}

export async function enviarTexto(to: string, texto: string): Promise<void> {
  for (const parte of trocear(texto)) {
    await graphPost({
      messaging_product: "whatsapp",
      recipient_type: "individual",
      to,
      type: "text",
      text: { preview_url: true, body: parte },
    });
  }
}

/** Marca el mensaje como leído (doble check azul) y muestra "escribiendo...". */
export async function marcarLeido(messageId: string): Promise<void> {
  await graphPost({
    messaging_product: "whatsapp",
    status: "read",
    message_id: messageId,
    typing_indicator: { type: "text" },
  }).catch((e) => console.warn("No se pudo marcar como leído:", (e as Error).message));
}

/** Descarga una imagen/documento que ha enviado el cliente. */
export async function descargarMedia(mediaId: string): Promise<{ data: Buffer; mimeType: string }> {
  const auth = { Authorization: `Bearer ${config.whatsappToken}` };
  const meta = await fetch(graph(mediaId), { headers: auth });
  if (!meta.ok) throw new Error(`Media ${mediaId}: ${meta.status}`);
  const { url, mime_type } = (await meta.json()) as { url: string; mime_type: string };
  const file = await fetch(url, { headers: auth });
  if (!file.ok) throw new Error(`Descarga media ${mediaId}: ${file.status}`);
  return { data: Buffer.from(await file.arrayBuffer()), mimeType: mime_type };
}

/** Comprueba la firma X-Hub-Signature-256 para aceptar solo avisos que vienen de Meta. */
export function firmaValida(rawBody: Buffer, header: string | undefined, secret = config.appSecret): boolean {
  if (!header?.startsWith("sha256=")) return false;
  const esperada = crypto.createHmac("sha256", secret).update(rawBody).digest("hex");
  const recibida = header.slice("sha256=".length);
  return (
    recibida.length === esperada.length &&
    crypto.timingSafeEqual(Buffer.from(recibida, "hex"), Buffer.from(esperada, "hex"))
  );
}

// ---- Tipos mínimos del webhook de WhatsApp Cloud API ----

export interface MensajeEntrante {
  from: string;
  id: string;
  timestamp: string;
  type: string;
  text?: { body: string };
  image?: { id: string; mime_type: string; caption?: string };
  document?: { id: string; mime_type: string; filename?: string; caption?: string };
  audio?: { id: string };
  location?: { latitude: number; longitude: number; name?: string; address?: string };
  interactive?: {
    type: string;
    button_reply?: { id: string; title: string };
    list_reply?: { id: string; title: string; description?: string };
  };
  button?: { text: string };
}

export interface WebhookPayload {
  object?: string;
  entry?: {
    changes?: {
      field?: string;
      value?: {
        contacts?: { wa_id: string; profile?: { name?: string } }[];
        messages?: MensajeEntrante[];
      };
    }[];
  }[];
}

export function extraerMensajes(
  payload: WebhookPayload,
): { mensaje: MensajeEntrante; nombrePerfil?: string }[] {
  const out: { mensaje: MensajeEntrante; nombrePerfil?: string }[] = [];
  for (const entry of payload.entry ?? []) {
    for (const change of entry.changes ?? []) {
      const value = change.value;
      for (const mensaje of value?.messages ?? []) {
        const contacto = value?.contacts?.find((c) => c.wa_id === mensaje.from);
        out.push({ mensaje, nombrePerfil: contacto?.profile?.name });
      }
    }
  }
  return out;
}
