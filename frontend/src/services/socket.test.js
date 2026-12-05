import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';

const { clientInstances } = vi.hoisted(() => ({
  clientInstances: []
}));

vi.mock('@stomp/stompjs', () => {
  return {
    Client: vi.fn((config) => {
      const subs = new Map();
      const instance = {
        ...config,
        active: false,
        connected: false,
        activate: vi.fn(function () {
          this.active = true;
        }),
        deactivate: vi.fn(function () {
          this.active = false;
          this.connected = false;
        }),
        subscribe: vi.fn((topic, cb) => {
          subs.set(topic, cb);
          return {
            unsubscribe: vi.fn(() => {
              if (subs.get(topic) === cb) subs.delete(topic);
            })
          };
        }),
        publish: vi.fn(),
        triggerConnect: (receipt = {}) => {
          instance.connected = true;
          instance.onConnect(receipt);
        },
        emitMessage: (topic, body) => {
          const cb = subs.get(topic);
          if (cb) cb({ body: JSON.stringify(body) });
        }
      };
      clientInstances.push(instance);
      return instance;
    })
  };
});

import socketService from './socket';

describe('SocketService (STOMP Client Manager)', () => {
  beforeEach(() => {
    clientInstances.length = 0;
    socketService.disconnect();
  });

  afterEach(() => {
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

  it('cancels pre-connect subscriptions on unsubscribe and preserves active subscriptions across reconnect', () => {
    socketService.connect({ token: 'tok-1', roomCode: 'XK92TZ' });
    const mockClient = clientInstances[0];
    expect(mockClient.reconnectDelay).toBe(1000);

    const departedCb = vi.fn();
    const firstGameCb = vi.fn();
    const remountedGameCb = vi.fn();

    const subLobby = socketService.subscribe('/topic/room/XK92TZ/players', departedCb);
    const subFirstGame = socketService.subscribe('/topic/room/XK92TZ/game-state', firstGameCb);

    // Unsubscribe before initial connect completes
    subLobby.unsubscribe();
    subFirstGame.unsubscribe();

    socketService.subscribe('/topic/room/XK92TZ/game-state', remountedGameCb);

    // Connect completes
    mockClient.triggerConnect();
    expect(mockClient.subscribe).toHaveBeenCalledTimes(1);
    expect(mockClient.subscribe).toHaveBeenCalledWith('/topic/room/XK92TZ/game-state', expect.any(Function));

    mockClient.emitMessage('/topic/room/XK92TZ/game-state', { phase: 'DRAWING' });
    expect(departedCb).not.toHaveBeenCalled();
    expect(firstGameCb).not.toHaveBeenCalled();
    expect(remountedGameCb).toHaveBeenCalledTimes(1);

    // Reconnect re-subscribes active game listener without restoring unsubscribed lobby listener
    mockClient.onWebSocketClose({});
    mockClient.triggerConnect();
    mockClient.emitMessage('/topic/room/XK92TZ/game-state', { phase: 'REVEAL' });
    expect(departedCb).not.toHaveBeenCalled();
    expect(remountedGameCb).toHaveBeenCalledTimes(2);
  });

  it('send returns false when disconnected and true when connected', () => {
    expect(socketService.send('/app/room/XK92TZ/guess', { guess: 'dragon' })).toBe(false);

    socketService.connect({ token: 'tok-1', roomCode: 'XK92TZ' });
    clientInstances[0].triggerConnect();
    expect(socketService.send('/app/room/XK92TZ/guess', { guess: 'dragon' })).toBe(true);
  });

  it('ignores delayed close/error callbacks from superseded client after switching rooms', () => {
    const oldDisconnect = vi.fn();
    const newDisconnect = vi.fn();

    socketService.connect({ token: 'tok-1', roomCode: 'ROOM11', onDisconnect: oldDisconnect });
    const oldClient = clientInstances[0];
    oldClient.triggerConnect();

    // Switch rooms before oldClient's asynchronous close arrives
    socketService.connect({ token: 'tok-1', roomCode: 'ROOM22', onDisconnect: newDisconnect });
    const newClient = clientInstances[1];
    newClient.triggerConnect();

    // Delayed close from oldClient fires after newClient is connected
    oldClient.onWebSocketClose({});

    expect(oldDisconnect).not.toHaveBeenCalled();
    expect(newDisconnect).not.toHaveBeenCalled();
    expect(socketService.connected).toBe(true);

    // Subscriptions added after delayed close still activate and receive messages
    const lateListener = vi.fn();
    socketService.subscribe('/topic/room/ROOM22/chat', lateListener);
    newClient.emitMessage('/topic/room/ROOM22/chat', { text: 'hello' });
    expect(lateListener).toHaveBeenCalledWith({ text: 'hello' });
  });
});
