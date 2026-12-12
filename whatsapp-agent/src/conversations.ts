import type Anthropic from "@anthropic-ai/sdk";
import { config } from "./config.js";
import { JsonStore } from "./store.js";

export interface Conversacion {
  telefono: string;
  nombrePerfil?: string;
  /** Solo texto de cliente y respuestas finales del agente (sin llamadas a herramientas). */
  historial: Anthropic.Beta.Messages.BetaMessageParam[];
  /** Mientras sea futura, el bot no responde: la conversación la lleva una persona. */
  derivadaHasta?: string;
  ultimoMensaje?: string;
}

let store: JsonStore<Record<string, Conversacion>> | undefined;
const conversaciones = () => (store ??= new JsonStore<Record<string, Conversacion>>("conversaciones", {}));

export function obtener(telefono: string): Conversacion {
  return conversaciones().get()[telefono] ?? { telefono, historial: [] };
}

export function guardar(conv: Conversacion): void {
  // Recorta el historial sin dejar un mensaje del agente como primero.
  let historial = conv.historial.slice(-config.historyLimit);
  while (historial.length && historial[0].role !== "user") historial = historial.slice(1);
  conversaciones().update((all) => {
    all[conv.telefono] = { ...conv, historial, ultimoMensaje: new Date().toISOString() };
  });
}

export function estaDerivada(conv: Conversacion, ahora = new Date()): boolean {
  return !!conv.derivadaHasta && new Date(conv.derivadaHasta) > ahora;
}

export function derivar(telefono: string, horas = config.handoffHours): void {
  const conv = obtener(telefono);
  conv.derivadaHasta = new Date(Date.now() + horas * 3600_000).toISOString();
  guardar(conv);
}

export function reactivarBot(telefono: string): boolean {
  const conv = conversaciones().get()[telefono];
  if (!conv) return false;
  conv.derivadaHasta = undefined;
  guardar(conv);
  return true;
}

export function borrarHistorial(telefono: string): void {
  const conv = obtener(telefono);
  conv.historial = [];
  conv.derivadaHasta = undefined;
  guardar(conv);
}
