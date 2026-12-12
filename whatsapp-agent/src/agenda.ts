import fs from "node:fs";
import path from "node:path";
import { config, DATA_DIR } from "./config.js";
import { JsonStore } from "./store.js";

export interface ConfigAgenda {
  duracion_minutos: number;
  dias_vista: number;
  antelacion_minima_horas: number;
  franjas: Record<string, [string, string][]>;
  dias_cerrados: string[];
}

export interface Cita {
  id: string;
  /** Hora local del negocio, formato "AAAA-MM-DD HH:MM". */
  inicio: string;
  duracion_minutos: number;
  tipo: string;
  telefono: string;
  nombre: string;
  motivo: string;
  direccion?: string;
  creada: string;
  estado: "confirmada" | "cancelada";
}

export function cargarAgenda(file = path.join(DATA_DIR, "agenda.json")): ConfigAgenda {
  return JSON.parse(fs.readFileSync(file, "utf8")) as ConfigAgenda;
}

let citasStore: JsonStore<Cita[]> | undefined;
const citas = () => (citasStore ??= new JsonStore<Cita[]>("citas", []));

const pad = (n: number) => String(n).padStart(2, "0");
const aMinutos = (hhmm: string) => {
  const [h, m] = hhmm.split(":").map(Number);
  return h * 60 + m;
};
const aHora = (min: number) => `${pad(Math.floor(min / 60))}:${pad(min % 60)}`;

/** Fecha y hora "AAAA-MM-DD HH:MM" de un instante en la zona horaria del negocio. */
export function horaLocal(instante: Date, tz = config.timezone): string {
  const parts = Object.fromEntries(
    new Intl.DateTimeFormat("en-CA", {
      timeZone: tz,
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
      hour: "2-digit",
      minute: "2-digit",
      hourCycle: "h23",
    })
      .formatToParts(instante)
      .map((p) => [p.type, p.value]),
  );
  return `${parts.year}-${parts.month}-${parts.day} ${parts.hour}:${parts.minute}`;
}

const NOMBRES_DIA = ["domingo", "lunes", "martes", "miércoles", "jueves", "viernes", "sábado"];

/** Día de la semana de una fecha "AAAA-MM-DD": 1=lunes ... 7=domingo. */
function diaSemana(fecha: string): number {
  const [y, m, d] = fecha.split("-").map(Number);
  const js = new Date(Date.UTC(y, m - 1, d)).getUTCDay();
  return js === 0 ? 7 : js;
}

export function nombreDia(fecha: string): string {
  return NOMBRES_DIA[diaSemana(fecha) % 7];
}

function sumarDias(fecha: string, n: number): string {
  const [y, m, d] = fecha.split("-").map(Number);
  const t = new Date(Date.UTC(y, m - 1, d + n));
  return `${t.getUTCFullYear()}-${pad(t.getUTCMonth() + 1)}-${pad(t.getUTCDate())}`;
}

/** Huecos libres a partir de ahora, opcionalmente solo de un día concreto. */
export function huecosLibres(
  opciones: { fecha?: string; ahora?: Date; agenda?: ConfigAgenda; ocupadas?: Cita[] } = {},
): string[] {
  const agenda = opciones.agenda ?? cargarAgenda();
  const ahora = opciones.ahora ?? new Date();
  const ocupadas = (opciones.ocupadas ?? citas().get()).filter((c) => c.estado === "confirmada");
  const minimo = horaLocal(new Date(ahora.getTime() + agenda.antelacion_minima_horas * 3600_000));
  const hoy = horaLocal(ahora).slice(0, 10);

  const libres: string[] = [];
  for (let i = 0; i < agenda.dias_vista; i++) {
    const fecha = sumarDias(hoy, i);
    if (opciones.fecha && fecha !== opciones.fecha) continue;
    if (agenda.dias_cerrados.includes(fecha)) continue;
    for (const [desde, hasta] of agenda.franjas[String(diaSemana(fecha))] ?? []) {
      for (
        let t = aMinutos(desde);
        t + agenda.duracion_minutos <= aMinutos(hasta);
        t += agenda.duracion_minutos
      ) {
        const inicio = `${fecha} ${aHora(t)}`;
        if (inicio < minimo) continue;
        if (seSolapa(inicio, agenda.duracion_minutos, ocupadas)) continue;
        libres.push(inicio);
      }
    }
  }
  return libres;
}

function seSolapa(inicio: string, duracion: number, ocupadas: Cita[]): boolean {
  const fecha = inicio.slice(0, 10);
  const a = aMinutos(inicio.slice(11));
  return ocupadas.some((c) => {
    if (c.inicio.slice(0, 10) !== fecha) return false;
    const b = aMinutos(c.inicio.slice(11));
    return a < b + c.duracion_minutos && b < a + duracion;
  });
}

export function reservarCita(
  datos: Omit<Cita, "id" | "creada" | "estado" | "duracion_minutos">,
  ahora = new Date(),
): { ok: true; cita: Cita } | { ok: false; motivo: string; alternativas: string[] } {
  const agenda = cargarAgenda();
  const libres = huecosLibres({ ahora, agenda });
  if (!libres.includes(datos.inicio)) {
    return {
      ok: false,
      motivo: "Ese hueco no está disponible (ocupado, fuera de horario o con poca antelación).",
      alternativas: libres.slice(0, 6),
    };
  }
  const cita: Cita = {
    ...datos,
    id: `C${Date.now().toString(36).toUpperCase()}`,
    duracion_minutos: agenda.duracion_minutos,
    creada: new Date().toISOString(),
    estado: "confirmada",
  };
  citas().update((lista) => lista.push(cita));
  return { ok: true, cita };
}

export function citasDeCliente(telefono: string, ahora = new Date()): Cita[] {
  const desde = horaLocal(ahora);
  return citas()
    .get()
    .filter((c) => c.telefono === telefono && c.estado === "confirmada" && c.inicio >= desde);
}

export function cancelarCita(telefono: string, id: string): Cita | undefined {
  let cancelada: Cita | undefined;
  citas().update((lista) => {
    const c = lista.find((x) => x.id === id && x.telefono === telefono && x.estado === "confirmada");
    if (c) {
      c.estado = "cancelada";
      cancelada = c;
    }
  });
  return cancelada;
}
