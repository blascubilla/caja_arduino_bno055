import { JsonStore } from "./store.js";

export interface Lead {
  id: string;
  telefono: string;
  nombre: string;
  tipo_cliente: "particular" | "autonomo" | "empresa";
  empresa?: string;
  necesidad: string;
  productos_interes?: string;
  presupuesto?: string;
  urgencia: "alta" | "media" | "baja";
  email?: string;
  notas?: string;
  creado: string;
}

let store: JsonStore<Lead[]> | undefined;
const leads = () => (store ??= new JsonStore<Lead[]>("leads", []));

export function guardarLead(datos: Omit<Lead, "id" | "creado">): Lead {
  const lead: Lead = { ...datos, id: `L${Date.now().toString(36).toUpperCase()}`, creado: new Date().toISOString() };
  leads().update((lista) => lista.push(lead));
  return lead;
}
