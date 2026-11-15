import { describe, it, expect, vi, beforeEach } from 'vitest';
import socketService from './socket';

describe('SocketService (STOMP Client Manager)', () => {
  beforeEach(() => {
    socketService.disconnect();
  });

  it('builds broker URL with token and room query parameters', () => {
    const url = socketService.getBrokerUrl('test-token-123', 'xk92tz');
    expect(url).toContain('token=test-token-123');
    expect(url).toContain('room=XK92TZ');
    expect(url).toMatch(/^wss?:\/\//);
  });

  it('initializes disconnected and with no active subscriptions', () => {
    expect(socketService.connected).toBe(false);
    expect(socketService.client).toBeNull();
    expect(socketService.subscriptions.size).toBe(0);
  });

  it('disconnect cleans up subscriptions and resets client state', () => {
    socketService.client = {
      deactivate: vi.fn()
    };
    socketService.connected = true;
    socketService.currentRoom = 'XK92TZ';
    socketService.currentToken = 'tok-1';
    socketService.subscriptions.set('/topic/room/XK92TZ/players', {
      unsubscribe: vi.fn()
    });

    socketService.disconnect();

    expect(socketService.connected).toBe(false);
    expect(socketService.client).toBeNull();
    expect(socketService.currentRoom).toBeNull();
    expect(socketService.currentToken).toBeNull();
    expect(socketService.subscriptions.size).toBe(0);
  });
});
