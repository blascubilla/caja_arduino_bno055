FROM node:22-slim
WORKDIR /app
COPY package*.json ./
RUN npm ci
COPY tsconfig.json ./
COPY src ./src
COPY data ./data
RUN npm run build && npm prune --omit=dev
ENV NODE_ENV=production
# Monta un volumen aquí para no perder conversaciones, citas y leads al redesplegar
VOLUME ["/app/data/runtime"]
EXPOSE 3000
CMD ["node", "dist/server.js"]
