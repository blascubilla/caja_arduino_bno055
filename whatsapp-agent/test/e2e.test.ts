/**
 * Prueba de punta a punta sin servicios reales: levanta el servidor con una API de Claude
 * y una API de WhatsApp falsas, manda un webhook firmado y comprueba la respuesta enviada.
 */
import { test } from "node:test";
import assert from "node:assert/strict";
import crypto from "node:crypto";
import fs from "node:fs";
import http from "node:http";
import os from "node:os";
import path from "node:path";
import { spawn } from "node:child_process";
import { setTimeout as sleep } from "node:timers/promises";

type Peticion = { url: string; body: any; headers: http.IncomingHttpHeaders };

function servidorFalso(responder: (p: Peticion) => unknown): Promise<{ port: number; peticiones: Peticion[]; close: () => void }> {
  const peticiones: Peticion[] = [];
  const srv = http.createServer((req, res) => {
    let data = "";
    req.on("data", (c) => (data += c));
    req.on("end", () => {
      const p = { url: req.url ?? "", body: data ? JSON.parse(data) : null, headers: req.headers };
      peticiones.push(p);
      res.setHeader("content-type", "application/json");
      res.end(JSON.stringify(responder(p)));
    });
  });
  return new Promise((ok) =>
    srv.listen(0, "127.0.0.1", () => ok({ port: (srv.address() as any).port, peticiones, close: () => srv.close() })),
  );
}

const mensaje = (content: unknown[], stop_reason: string) => ({
  id: "msg_test", type: "message", role: "assistant", model: "claude-opus-5-5",
  content, stop_reason, stop_sequence: null, usage: { input_tokens: 10, output_tokens: 10 },
});

test("webhook → Claude (con herramienta) → respuesta por WhatsApp", async () => {
  const claude = await servidorFalso((p) => {
    const ultimo = p.body.messages.at(-1);
    const hayResultado = Array.isArray(ultimo.content) && ultimo.content.some((b: any) => b.type === "tool_result");
    return hayResultado
      ? mensaje([{ type: "text", text: "Te recomiendo el *ASUS TUF Gaming A15* por 1199." }], "end_turn")
      : mensaje([{ type: "tool_use", id: "tu_1", name: "buscar_productos", input: { consulta: "portátil gaming" } }], "tool_use");
  });
  const graph = await servidorFalso(() => ({ messages: [{ id: "wamid.out" }] }));
  const PORT = 3999;
  const SECRET = "app-secret";
  const runtime = fs.mkdtempSync(path.join(os.tmpdir(), "wa-e2e-"));

  const proc = spawn(process.execPath, ["--import", "tsx", "src/server.ts"], {
    env: {
      ...process.env,
      PORT: String(PORT),
      ANTHROPIC_API_KEY: "test",
      ANTHROPIC_BASE_URL: `http://127.0.0.1:${claude.port}`,
      GRAPH_BASE_URL: `http://127.0.0.1:${graph.port}`,
      WHATSAPP_TOKEN: "tok",
      WHATSAPP_PHONE_NUMBER_ID: "123",
      WHATSAPP_VERIFY_TOKEN: "verifica",
      WHATSAPP_APP_SECRET: SECRET,
      OWNER_PHONE: "",
      RUNTIME_DIR: runtime,
      AGRUPAR_MS: "100",
    },
    stdio: ["ignore", "pipe", "pipe"],
  });
  let log = "";
  proc.stdout.on("data", (d) => (log += d));
  proc.stderr.on("data", (d) => (log += d));

  try {
    for (let i = 0; i < 50 && !log.includes("escuchando"); i++) await sleep(100);
    const base = `http://127.0.0.1:${PORT}`;

    const verif = await fetch(`${base}/webhook?hub.mode=subscribe&hub.verify_token=verifica&hub.challenge=42`);
    assert.equal(await verif.text(), "42");
    assert.equal((await fetch(`${base}/webhook?hub.mode=subscribe&hub.verify_token=mal&hub.challenge=1`)).status, 403);

    const body = JSON.stringify({
      object: "whatsapp_business_account",
      entry: [{ changes: [{ field: "messages", value: {
        contacts: [{ wa_id: "34611222333", profile: { name: "Ana" } }],
        messages: [{ from: "34611222333", id: "wamid.in1", timestamp: "0", type: "text", text: { body: "Busco un portátil para jugar" } }],
      } }] }],
    });
    const sinFirma = await fetch(`${base}/webhook`, { method: "POST", headers: { "content-type": "application/json" }, body });
    assert.equal(sinFirma.status, 401);

    const firma = "sha256=" + crypto.createHmac("sha256", SECRET).update(body).digest("hex");
    const ok = await fetch(`${base}/webhook`, {
      method: "POST",
      headers: { "content-type": "application/json", "x-hub-signature-256": firma },
      body,
    });
    assert.equal(ok.status, 200);

    for (let i = 0; i < 50 && !graph.peticiones.some((p) => p.body?.type === "text"); i++) await sleep(100);

    // Claude recibió el system prompt, las herramientas y el resultado real del catálogo.
    assert.equal(claude.peticiones.length, 2, log);
    const primera = claude.peticiones[0].body;
    assert.equal(primera.model, "claude-opus-5-5");
    assert.equal(primera.fallbacks, "default");
    assert.equal(primera.output_config.effort, "medium");
    assert.ok(primera.tools.some((t: any) => t.name === "agendar_cita"));
    assert.ok(JSON.stringify(primera.system).includes("asistente virtual"));
    const resultado = JSON.stringify(claude.peticiones[1].body.messages.at(-1));
    assert.ok(resultado.includes("NB-002"), resultado);

    // Se marcó como leído y se envió la respuesta al cliente.
    assert.ok(graph.peticiones.some((p) => p.body?.status === "read" && p.body?.message_id === "wamid.in1"));
    const enviado = graph.peticiones.find((p) => p.body?.type === "text");
    assert.equal(enviado?.body.to, "34611222333");
    assert.match(enviado?.body.text.body, /ASUS TUF/);
    assert.equal(enviado?.headers.authorization, "Bearer tok");

    // El historial quedó guardado para el siguiente mensaje.
    const convs = JSON.parse(fs.readFileSync(path.join(runtime, "conversaciones.json"), "utf8"));
    assert.equal(convs["34611222333"].historial.length, 2);
  } finally {
    proc.kill();
    claude.close();
    graph.close();
  }
});
