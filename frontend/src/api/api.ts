import axios from "axios";

// The backend exposes all REST controllers under /api.
// Vite proxies /api to localhost:8080 in development.
// VITE_API_URL can be either a backend origin or a full /api base.
const configured = (import.meta.env.VITE_API_URL ?? "").trim().replace(/\/+$/, "");
const baseURL = !configured ? "/api" : (configured.endsWith("/api") ? configured : `${configured}/api`);

export const api = axios.create({ baseURL });

api.interceptors.request.use((config) => {
    const token = localStorage.getItem("token");

    if (token) {
        config.headers.Authorization = `Bearer ${token}`;
    }

    return config;
});