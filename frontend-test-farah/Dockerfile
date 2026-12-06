# ── Site LIMTIC (Angular 21, rendu par un petit serveur Node) ────────────
# Étape 1 : build de production (API appelée en relatif sur /api)
FROM node:22-slim AS build
WORKDIR /src
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN npm run build

# Étape 2 : exécution. Le serveur sert le site et relaie /api vers le backend (API_INTERNE).
FROM node:22-alpine
WORKDIR /app
ENV NODE_ENV=production PORT=4000 API_INTERNE=http://backend:8080
COPY --from=build /src/dist/app-chercheurs ./dist/app-chercheurs
USER node
EXPOSE 4000
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
  CMD wget -qO- http://localhost:4000/ > /dev/null || exit 1
CMD ["node", "dist/app-chercheurs/server/server.mjs"]
