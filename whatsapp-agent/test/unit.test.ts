import { test } from "node:test";
import assert from "node:assert/strict";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";

process.env.RUNTIME_DIR = fs.mkdtempSync(path.join(os.tmpdir(), "wa-unit-"));
process.env.TIMEZONE = "Europe/Madrid";

const { buscarProductos } = await import("../src/catalog.js");
const { huecosLibres, horaLocal, cargarAgenda } = await import("../src/agenda.js");
const { trocear, firmaValida, extraerMensajes } = await import("../src/whatsapp.js");

test("busca productos por palabras, sin acentos y con filtros", () => {
  const gaming = buscarProductos({ consulta: "portátil gaming" });
  assert.equal(gaming[0].sku, "NB-002");
  const baratos = buscarProductos({ consulta: "portatil", precio_max: 800 });
  assert.ok(baratos.every((p) => p.precio != null && p.precio <= 800));
  const enStock = buscarProductos({ consulta: "macbook", solo_en_stock: true });
  assert.equal(enStock.length, 0);
  assert.equal(buscarProductos({ consulta: "office" })[0].sku, "SW-001");
});

test("huecos: respeta horario, antelación, días cerrados y citas ocupadas", () => {
  const agenda = cargarAgenda();
  // Lunes 14/12/2026 08:00 en Madrid (07:00 UTC)
  const ahora = new Date("2026-12-14T07:00:00Z");
  assert.equal(horaLocal(ahora), "2026-12-14 08:00");
  const lunes = huecosLibres({ ahora, agenda, fecha: "2026-12-14", ocupadas: [] });
  assert.equal(lunes[0], "2026-12-14 10:00"); // 2 h de antelación mínima
  assert.ok(!lunes.includes("2026-12-14 14:00")); // pausa de mediodía
  assert.ok(lunes.includes("2026-12-14 19:00"));
  assert.ok(!lunes.includes("2026-12-14 20:00"));
  assert.deepEqual(huecosLibres({ ahora, agenda, fecha: "2026-12-20", ocupadas: [] }), []); // domingo
  assert.deepEqual(huecosLibres({ ahora, agenda, fecha: "2026-12-25", ocupadas: [] }), []); // cerrado
  const ocupada = {
    id: "X", inicio: "2026-12-15 10:00", duracion_minutos: 60, tipo: "t", telefono: "1",
    nombre: "n", motivo: "m", creada: "", estado: "confirmada" as const,
  };
  const martes = huecosLibres({ ahora, agenda, fecha: "2026-12-15", ocupadas: [ocupada] });
  assert.ok(!martes.includes("2026-12-15 10:00"));
  assert.ok(martes.includes("2026-12-15 11:00"));
});

test("trocea mensajes largos para WhatsApp", () => {
  const largo = Array.from({ length: 50 }, (_, i) => `Párrafo ${i} ${"x".repeat(200)}`).join("\n\n");
  const partes = trocear(largo);
  assert.ok(partes.length > 1);
  assert.ok(partes.every((p) => p.length <= 3800));
  assert.deepEqual(trocear("hola"), ["hola"]);
});

test("firma del webhook", () => {
  const body = Buffer.from('{"a":1}');
  const firma = "sha256=" + crypto.createHmac("sha256", "secreto").update(body).digest("hex");
  assert.ok(firmaValida(body, firma, "secreto"));
  assert.ok(!firmaValida(body, firma, "otro"));
  assert.ok(!firmaValida(body, undefined, "secreto"));
  assert.ok(!firmaValida(body, "sha256=abc", "secreto"));
});

test("extrae mensajes y nombre de perfil del webhook", () => {
  const r = extraerMensajes({
    entry: [{ changes: [{ value: {
      contacts: [{ wa_id: "34611", profile: { name: "Ana" } }],
      messages: [{ from: "34611", id: "m1", timestamp: "0", type: "text", text: { body: "hola" } }],
    } }] }],
  });
  assert.equal(r.length, 1);
  assert.equal(r[0].nombrePerfil, "Ana");
});
