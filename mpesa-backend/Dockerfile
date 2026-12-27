FROM node:20-slim

WORKDIR /app

COPY package.json ./
RUN npm install --omit=dev

COPY config.js darajaClient.js server.js ./
COPY middleware ./middleware
COPY routes ./routes

ENV NODE_ENV=production
EXPOSE 8080
USER node

CMD ["node", "server.js"]
