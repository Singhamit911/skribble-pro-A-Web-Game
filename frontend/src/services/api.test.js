import { describe, it, expect, beforeEach, vi } from 'vitest';
import api from './api';
import { useGameStore } from '../store/gameStore';
import socketService from './socket';

describe('API service (Axios interceptors)', () => {
  beforeEach(() => {
    sessionStorage.clear();
    useGameStore.getState().clearSession();
    useGameStore.getState().setRoom(null);
    useGameStore.getState().setPlayers([]);
    useGameStore.getState().setGameState(null);
    vi.restoreAllMocks();
  });

  it('should not attach Authorization header if session token is absent', () => {
    const interceptor = api.interceptors.request.handlers[0].fulfilled;
    const config = { headers: {} };

    const modifiedConfig = interceptor(config);
    expect(modifiedConfig.headers.Authorization).toBeUndefined();
  });

  it('should automatically attach Authorization Bearer token from current tab session', () => {
    useGameStore.getState().setSession({
      sessionToken: 'test-token-777',
      guestId: 'guest-777',
      name: 'Alice',
      color: '#FF6B6B'
    });

    const interceptor = api.interceptors.request.handlers[0].fulfilled;
    const config = { headers: {} };

    const modifiedConfig = interceptor(config);
    expect(modifiedConfig.headers.Authorization).toBe('Bearer test-token-777');
  });

  it('should fall back to sessionStorage token when store session token is missing', () => {
    sessionStorage.setItem('skribblepro_session_token', 'fallback-token-888');

    const interceptor = api.interceptors.request.handlers[0].fulfilled;
    const config = { headers: {} };

    const modifiedConfig = interceptor(config);
    expect(modifiedConfig.headers.Authorization).toBe('Bearer fallback-token-888');
  });

  it('should pass through successful responses unchanged', () => {
    const responseInterceptor = api.interceptors.response.handlers[0].fulfilled;
    const mockResponse = { status: 200, data: { ok: true } };

    expect(responseInterceptor(mockResponse)).toBe(mockResponse);
  });

  it('should clear session, store state, and disconnect socket on 401 Unauthorized', async () => {
    useGameStore.getState().setSession({
      sessionToken: 'expired-token',
      guestId: 'guest-123',
      name: 'Alice',
      color: '#FF6B6B'
    });
    useGameStore.getState().setRoom({ code: 'XK92TZ' });
    useGameStore.getState().setPlayers([{ guestId: 'guest-123', name: 'Alice' }]);
    useGameStore.getState().setGameState({ status: 'IN_PROGRESS' });
    const disconnectSpy = vi.spyOn(socketService, 'disconnect').mockImplementation(() => {});

    const errorInterceptor = api.interceptors.response.handlers[0].rejected;
    const unauthorizedError = { response: { status: 401 } };

    await expect(errorInterceptor(unauthorizedError)).rejects.toBe(unauthorizedError);

    expect(useGameStore.getState().session.sessionToken).toBeNull();
    expect(sessionStorage.getItem('skribblepro_session_token')).toBeNull();
    expect(useGameStore.getState().room).toBeNull();
    expect(useGameStore.getState().players).toEqual([]);
    expect(useGameStore.getState().gameState).toBeNull();
    expect(disconnectSpy).toHaveBeenCalledTimes(1);
  });

  it('should keep session intact on non-401 errors (e.g. 404 or 500)', async () => {
    useGameStore.getState().setSession({
      sessionToken: 'valid-token',
      guestId: 'guest-123',
      name: 'Alice',
      color: '#FF6B6B'
    });
    const disconnectSpy = vi.spyOn(socketService, 'disconnect').mockImplementation(() => {});

    const errorInterceptor = api.interceptors.response.handlers[0].rejected;
    const notFoundError = { response: { status: 404 } };

    await expect(errorInterceptor(notFoundError)).rejects.toBe(notFoundError);

    expect(useGameStore.getState().session.sessionToken).toBe('valid-token');
    expect(sessionStorage.getItem('skribblepro_session_token')).toBe('valid-token');
    expect(disconnectSpy).not.toHaveBeenCalled();
  });
});
