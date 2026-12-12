/**
 * Prueba el agente desde la terminal, sin WhatsApp:  npm run chat
 * Necesita ANTHROPIC_API_KEY en .env. Los avisos al dueño se muestran aquí.
 */
import readline from "node:readline/promises";
import { stdin as input, stdout as output } from "node:process";
import { responder } from "../src/agent.js";
import * as conversaciones from "../src/conversations.js";

const TELEFONO = process.env.CHAT_TELEFONO ?? "34600000000";
const rl = readline.createInterface({ input, output });

console.log("Simulador de cliente. Escribe tus mensajes. /reset borra la conversación, /salir termina.\n");
conversaciones.borrarHistorial(TELEFONO);

while (true) {
  const texto = (await rl.question("Cliente> ")).trim();
  if (!texto) continue;
  if (texto === "/salir") break;
  if (texto === "/reset") {
    conversaciones.borrarHistorial(TELEFONO);
    console.log("(conversación reiniciada)\n");
    continue;
  }
  const r = await responder({ telefono: TELEFONO, nombrePerfil: "Cliente de prueba", texto }, async (aviso) => {
    console.log(`\n  [AVISO AL DUEÑO]\n  ${aviso.replace(/\n/g, "\n  ")}\n`);
  });
  console.log(`\nAgente> ${r.texto}\n`);
  if (r.derivada) {
    console.log("(conversación derivada a una persona; /reset para seguir probando)\n");
  }
}
rl.close();
