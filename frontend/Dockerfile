# --- Stage 1: Сборка ---
FROM node:20-alpine AS build

WORKDIR /app

# Сначала копируем только файлы зависимостей (кэширование слоёв)
COPY package.json package-lock.json* ./
RUN npm ci

# Копируем исходники и собираем
COPY . .
RUN npm run build

# --- Stage 2: Nginx для раздачи статики ---
FROM nginx:1.27-alpine

# Копируем собранное приложение
COPY --from=build /app/dist /usr/share/nginx/html

# Копируем конфиг nginx для SPA
COPY nginx.conf /etc/nginx/conf.d/default.conf

EXPOSE 80

CMD ["nginx", "-g", "daemon off;"]
