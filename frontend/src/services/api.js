import axios from 'axios';
import { useGameStore } from '../store/gameStore';
import socketService from './socket';

const api = axios.create({
  baseURL: '/',
  headers: {
    'Content-Type': 'application/json'
  }
});

// Automatically inject current tab's session token if available
api.interceptors.request.use((config) => {
  const token = useGameStore.getState().session?.sessionToken || sessionStorage.getItem('skribblepro_session_token');
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

// Auto-logout and reset stale client state on 401 Unauthorized (e.g. Redis session expired/lost)
api.interceptors.response.use(
  (response) => response,
  (error) => {
    if (error.response?.status === 401) {
      const store = useGameStore.getState();
      store.clearSession();
      store.setRoom(null);
      store.setPlayers([]);
      store.setGameState(null);
      socketService.disconnect();
    }
    return Promise.reject(error);
  }
);

export default api;
