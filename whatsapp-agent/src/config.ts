import "dotenv/config";
import path from "node:path";
import { fileURLToPath } from "node:url";

const here = path.dirname(fileURLToPath(import.meta.url));

/** Carpeta del proyecto (funciona igual desde src/ con tsx que desde dist/ compilado). */
export const ROOT_DIR = path.resolve(here, "..");
export const DATA_DIR = process.env.DATA_DIR ?? path.join(ROOT_DIR, "data");
/** Datos que genera el bot (conversaciones, citas, leads). No se suben a git. */
export const RUNTIME_DIR = process.env.RUNTIME_DIR ?? path.join(DATA_DIR, "runtime");

export const config = {
  port: Number(process.env.PORT ?? 3000),

  claudeModel: process.env.CLAUDE_MODEL ?? "claude-opus-5-5",
  claudeEffort: (process.env.CLAUDE_EFFORT ?? "medium") as "low" | "medium" | "high",

  whatsappToken: process.env.WHATSAPP_TOKEN ?? "",
  phoneNumberId: process.env.WHATSAPP_PHONE_NUMBER_ID ?? "",
  verifyToken: process.env.WHATSAPP_VERIFY_TOKEN ?? "",
  appSecret: process.env.WHATSAPP_APP_SECRET ?? "",
  graphVersion: process.env.GRAPH_API_VERSION ?? "v23.0",
  graphBaseUrl: process.env.GRAPH_BASE_URL ?? "https://graph.facebook.com",

  ownerPhone: (process.env.OWNER_PHONE ?? "").replace(/\D/g, ""),
  timezone: process.env.TIMEZONE ?? "Europe/Madrid",
  handoffHours: Number(process.env.HANDOFF_HOURS ?? 12),

  /** Mensajes (usuario + agente) que se recuerdan por cliente. */
  historyLimit: Number(process.env.HISTORY_LIMIT ?? 30),
};

export function missingWhatsappConfig(): string[] {
  const required: Record<string, string> = {
    WHATSAPP_TOKEN: config.whatsappToken,
    WHATSAPP_PHONE_NUMBER_ID: config.phoneNumberId,
    WHATSAPP_VERIFY_TOKEN: config.verifyToken,
    WHATSAPP_APP_SECRET: config.appSecret,
  };
  return Object.entries(required)
    .filter(([, v]) => !v)
    .map(([k]) => k);
}
