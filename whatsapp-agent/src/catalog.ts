import fs from "node:fs";
import path from "node:path";
import { DATA_DIR } from "./config.js";

export interface Producto {
  sku: string;
  nombre: string;
  categoria: string;
  marca: string;
  precio: number | null;
  stock: number | null;
  descripcion: string;
  etiquetas: string[];
}

export interface FiltroCatalogo {
  consulta?: string;
  categoria?: string;
  precio_max?: number;
  solo_en_stock?: boolean;
}

const normalizar = (s: string) =>
  s
    .toLowerCase()
    .normalize("NFD")
    .replace(/[̀-ͯ]/g, "");

/** Se lee del disco en cada búsqueda: puedes editar catalogo.json sin reiniciar el bot. */
export function cargarCatalogo(file = path.join(DATA_DIR, "catalogo.json")): Producto[] {
  const raw = JSON.parse(fs.readFileSync(file, "utf8")) as { productos: Producto[] };
  return raw.productos;
}

export function categorias(productos = cargarCatalogo()): string[] {
  return [...new Set(productos.map((p) => p.categoria))].sort();
}

export function buscarProductos(
  filtro: FiltroCatalogo,
  productos = cargarCatalogo(),
  limite = 8,
): Producto[] {
  const palabras = normalizar(filtro.consulta ?? "")
    .split(/[^a-z0-9]+/)
    .filter((w) => w.length > 1);

  const resultados = productos
    .filter((p) => !filtro.categoria || normalizar(p.categoria) === normalizar(filtro.categoria))
    .filter((p) => filtro.precio_max == null || (p.precio != null && p.precio <= filtro.precio_max))
    .filter((p) => !filtro.solo_en_stock || p.stock == null || p.stock > 0)
    .map((p) => {
      const nombre = normalizar(`${p.nombre} ${p.marca} ${p.sku}`);
      const resto = normalizar(`${p.categoria} ${p.etiquetas.join(" ")} ${p.descripcion}`);
      let puntos = 0;
      for (const w of palabras) {
        if (nombre.includes(w)) puntos += 3;
        else if (resto.includes(w)) puntos += 1;
      }
      return { p, puntos };
    })
    .filter(({ puntos }) => palabras.length === 0 || puntos > 0)
    .sort((a, b) => b.puntos - a.puntos);

  return resultados.slice(0, limite).map(({ p }) => p);
}

export function formatoProducto(p: Producto): string {
  const precio = p.precio == null ? "precio: bajo presupuesto" : `precio: ${p.precio}`;
  const stock =
    p.stock == null ? "" : p.stock > 0 ? ` | stock: ${p.stock} uds` : " | SIN STOCK (se puede encargar)";
  return `[${p.sku}] ${p.nombre} | ${precio}${stock} | ${p.descripcion}`;
}
