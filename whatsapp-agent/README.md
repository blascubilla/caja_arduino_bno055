# Agente de WhatsApp con Claude — tienda de informática, electrónica y software

Un asistente que atiende tu WhatsApp Business las 24 horas:

- **Responde dudas** con los datos reales de tu negocio (horarios, envíos, pagos, garantía) que pones en `data/negocio.md`.
- **Recomienda productos** buscando en tu catálogo (`data/catalogo.json`), con precio y stock reales. Nunca inventa precios.
- **Cualifica clientes** (sobre todo empresas y servicios) y te avisa por WhatsApp con un resumen del lead.
- **Agenda citas** (visita técnica, demo en tienda, videollamada, entrega para reparar) en tu horario (`data/agenda.json`), sin solapes, y te avisa de cada reserva.
- **Te pasa la conversación** cuando hay una queja, una garantía, un descuento o el cliente pide una persona. A partir de ahí el bot se calla con ese cliente durante unas horas.
- **Entiende fotos** (un equipo roto, una captura de un error). Si el cliente envía una nota de voz, le pide que la escriba.
- Agrupa los mensajes que el cliente manda seguidos y responde una sola vez.

Funciona con la **API oficial de WhatsApp de Meta** (Cloud API) y con **Claude** (Anthropic). No hay cuota mensual de ninguna plataforma intermedia.

## Estructura

```
data/negocio.md      ← RELLENA ESTO: la ficha de tu negocio
data/catalogo.json   ← tus productos, licencias y servicios (ahora hay ejemplos)
data/agenda.json     ← horario para citas, duración, festivos
data/runtime/        ← lo que genera el bot: conversaciones, citas.json, leads.json
src/agent.ts         ← instrucciones del agente y sus herramientas
src/server.ts        ← webhook de WhatsApp
scripts/chat.ts      ← simulador para probar desde la terminal
```

Puedes editar `negocio.md`, `catalogo.json` y `agenda.json` sin reiniciar el bot.

## 1. Probarlo en tu ordenador (sin WhatsApp)

Necesitas Node.js 20 o superior.

```bash
cd whatsapp-agent
npm install
cp .env.example .env      # pon tu ANTHROPIC_API_KEY
npm run chat              # escribe como si fueras un cliente
```

La clave de API se crea en https://platform.claude.com, en **Settings → API Keys**. Necesita saldo.

Prueba cosas como:
- «Busco un portátil para la universidad, unos 800»
- «Tengo una oficina con 12 ordenadores y queremos mantenimiento»
- «¿Me podéis venir a instalar el wifi el jueves?»
- «Quiero hablar con una persona»

## 2. Conectar WhatsApp (Meta Cloud API)

1. Entra en https://developers.facebook.com, crea una app de tipo **Business** y añade el producto **WhatsApp**.
2. En **WhatsApp → Configuración de la API** tienes un número de prueba y su **Phone number ID**. Para producción, añade tu número de empresa:
   - Puedes usar un número nuevo.
   - Si tu número ya está en la app WhatsApp Business, Meta permite conectarlo sin perder la app (coexistencia), según el país.
3. Crea un **token permanente**: en Business Settings → Usuarios del sistema, crea un usuario de sistema con los permisos `whatsapp_business_messaging` y `whatsapp_business_management`, y genera el token.
4. En **Configuración de la app → Básica**, copia el **App secret**.
5. Rellena `.env`:
   - `WHATSAPP_TOKEN`
   - `WHATSAPP_PHONE_NUMBER_ID`
   - `WHATSAPP_APP_SECRET`
   - `WHATSAPP_VERIFY_TOKEN`: una palabra que te inventes.
   - `OWNER_PHONE`: tu móvil personal, para recibir los avisos.
   - `TIMEZONE`: tu zona horaria.
6. Publica el servidor (paso 3) y en **WhatsApp → Configuración → Webhook** pon:
   - URL de devolución de llamada: `https://TU-DOMINIO/webhook`
   - Token de verificación: el mismo `WHATSAPP_VERIFY_TOKEN`
   - Suscríbete al campo **messages**.

Para probarlo antes de publicarlo, puedes exponer tu ordenador con un túnel: `npx localtunnel --port 3000` o `cloudflared tunnel --url http://localhost:3000`, y luego `npm run dev`.

## 3. Publicarlo

Cualquier servicio que ejecute Node o Docker sirve: Railway, Render, Fly.io o un VPS.

```bash
docker build -t whatsapp-agent .
docker run -d --env-file .env -p 3000:3000 -v $(pwd)/runtime:/app/data/runtime whatsapp-agent
```

Monta un **volumen persistente** en `data/runtime`. Si no lo haces, perderás las citas, los leads y el historial en cada despliegue. Ejecuta **una sola instancia**: la cola de mensajes está en memoria.

## Comandos para ti (desde tu `OWNER_PHONE`)

| Comando | Qué hace |
|---|---|
| `/bot 34600111222` | Reactiva el bot con ese cliente (después de una derivación) |
| `/pausa 34600111222` | Silencia el bot con ese cliente para atenderlo tú |
| `/reset 34600111222` | Borra el historial de ese cliente |
| `/ayuda` | Lista los comandos |

Fuera de esos comandos, si escribes al número del bot desde tu móvil, te atiende como a un cliente. Es útil para probarlo.

## Costes aproximados

- **WhatsApp:** responder a un cliente que te ha escrito (mensajes de servicio dentro de las 24 h) es gratis en la Cloud API. Las plantillas, como las campañas o escribir tú primero a un cliente, tienen coste según el país.
- **Claude:** el modelo por defecto es `claude-opus-5-5`, con caché de instrucciones activada. Cuenta con unos pocos céntimos por mensaje respondido. Puedes bajarlo con `CLAUDE_EFFORT=low` o cambiar de modelo en `CLAUDE_MODEL`.

## Límites y próximos pasos

- **Avisos al dueño:** WhatsApp solo deja enviarte mensajes libres si tú has escrito al número del bot en las últimas 24 h. Para no perder avisos, escríbele algo cada día o añade una plantilla de aviso aprobada. Los avisos salen siempre también en el log del servidor.
- **Citas:** se guardan en `data/runtime/citas.json`. El siguiente paso natural es sincronizarlas con Google Calendar.
- **Catálogo:** es un JSON. Si tienes tienda online (WooCommerce, Shopify, PrestaShop) o un ERP, se puede leer de ahí en tiempo real.
- **Notas de voz:** de momento no se transcriben.

## Tests

```bash
npm test
```

Prueban el catálogo, la agenda, la firma del webhook y el flujo completo webhook → Claude → herramienta → respuesta por WhatsApp. Usan una API de Claude y una de WhatsApp simuladas, así que no gastan nada.
