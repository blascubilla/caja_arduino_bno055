import fs from "node:fs";
import path from "node:path";
import { RUNTIME_DIR } from "./config.js";

/**
 * Almacén JSON muy simple en disco. Suficiente para un negocio pequeño;
 * si creces, cámbialo por una base de datos (SQLite, Postgres...).
 */
export class JsonStore<T> {
  private readonly file: string;
  private data: T;

  constructor(name: string, initial: T) {
    fs.mkdirSync(RUNTIME_DIR, { recursive: true });
    this.file = path.join(RUNTIME_DIR, `${name}.json`);
    this.data = fs.existsSync(this.file)
      ? (JSON.parse(fs.readFileSync(this.file, "utf8")) as T)
      : initial;
  }

  get(): T {
    return this.data;
  }

  update(fn: (data: T) => void): void {
    fn(this.data);
    const tmp = `${this.file}.tmp`;
    fs.writeFileSync(tmp, JSON.stringify(this.data, null, 2));
    fs.renameSync(tmp, this.file);
  }
}
