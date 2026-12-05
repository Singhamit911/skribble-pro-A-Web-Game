import { Client } from '@stomp/stompjs';

class SocketService {
  constructor() {
    this.client = null;
    this.subscriptions = new Map();
    this.listeners = new Set();
    this.connected = false;
    this.currentRoom = null;
    this.currentToken = null;
    this.onConnectCallback = null;
    this.onErrorCallback = null;
    this.onDisconnectCallback = null;
  }

  getBrokerUrl(token, roomCode) {
    const isHttps = typeof window !== 'undefined' && window.location.protocol === 'https:';
    const protocol = isHttps ? 'wss:' : 'ws:';
    const host = typeof window !== 'undefined' ? window.location.host : 'localhost:5173';
    const baseUrl = import.meta.env?.VITE_WS_URL || `${protocol}//${host}/ws`;
    const url = new URL(baseUrl, typeof window !== 'undefined' ? window.location.href : 'http://localhost:5173');
    if (token) url.searchParams.set('token', token);
    if (roomCode) url.searchParams.set('room', roomCode.toUpperCase());
    return url.toString();
  }

  connect({ token, roomCode, onConnect, onError, onDisconnect }) {
    if (this.client && this.client.active && this.currentRoom === roomCode && this.currentToken === token) {
      this.onConnectCallback = onConnect || null;
      this.onErrorCallback = onError || null;
      this.onDisconnectCallback = onDisconnect || null;
      if (this.onConnectCallback && this.connected) {
        this.onConnectCallback();
      }
      return;
    }

    if (this.client && this.client.active) {
      this.disconnect();
    }

    this.currentRoom = roomCode;
    this.currentToken = token;
    this.onConnectCallback = onConnect || null;
    this.onErrorCallback = onError || null;
    this.onDisconnectCallback = onDisconnect || null;

    const brokerURL = this.getBrokerUrl(token, roomCode);

    const client = new Client({
      brokerURL,
      reconnectDelay: 1000,
      heartbeatIncoming: 10000,
      heartbeatOutgoing: 10000,
      onConnect: (receipt) => {
        if (this.client !== client) return;
        this.connected = true;
        this._resubscribeAll();
        if (this.onConnectCallback) this.onConnectCallback(receipt);
      },
      onStompError: (frame) => {
        if (this.client !== client) return;
        console.error('[STOMP Error]', frame.headers['message'], frame.body);
        if (this.onErrorCallback) this.onErrorCallback(frame);
      },
      onWebSocketClose: (event) => {
        if (this.client !== client) return;
        this.connected = false;
        this.subscriptions.clear();
        this.listeners.forEach((entry) => {
          entry.stompSub = null;
        });
        if (this.onDisconnectCallback) this.onDisconnectCallback(event);
      }
    });

    this.client = client;
    client.activate();
  }

  _resubscribeAll() {
    this.subscriptions.clear();
    this.listeners.forEach((entry) => {
      if (!entry.cancelled) {
        this._activateSubscription(entry);
      }
    });
  }

  _activateSubscription(entry) {
    if (!this.client || !this.connected || entry.cancelled) {
      return;
    }
    if (entry.stompSub) {
      try {
        entry.stompSub.unsubscribe();
      } catch (_) {}
    }
    const stompSub = this.client.subscribe(entry.topic, (message) => {
      if (entry.cancelled) return;
      try {
        const data = JSON.parse(message.body);
        entry.callback(data);
      } catch (e) {
        entry.callback(message.body);
      }
    });
    entry.stompSub = stompSub;
    this.subscriptions.set(entry.id, stompSub);
  }

  _removeListener(entry) {
    entry.cancelled = true;
    this.listeners.delete(entry);
    if (entry.stompSub) {
      try {
        entry.stompSub.unsubscribe();
      } catch (_) {}
      entry.stompSub = null;
    }
    this.subscriptions.delete(entry.id);
  }

  subscribe(topic, callback) {
    if (!this.client) return null;

    const entry = {
      id: Symbol(topic),
      topic,
      callback,
      stompSub: null,
      cancelled: false
    };
    this.listeners.add(entry);

    if (this.connected && this.client.connected) {
      this._activateSubscription(entry);
    }

    return {
      unsubscribe: () => {
        this._removeListener(entry);
      }
    };
  }

  send(destination, body = {}) {
    if (this.client && this.client.connected) {
      this.client.publish({
        destination,
        body: typeof body === 'string' ? body : JSON.stringify(body)
      });
      return true;
    }
    console.warn('[STOMP] Cannot send message, client not connected:', destination);
    return false;
  }

  unsubscribe(topic) {
    this.listeners.forEach((entry) => {
      if (entry.topic === topic) {
        this._removeListener(entry);
      }
    });
    const directSub = this.subscriptions.get(topic);
    if (directSub) {
      try {
        directSub.unsubscribe();
      } catch (_) {}
      this.subscriptions.delete(topic);
    }
  }

  disconnect() {
    this.listeners.forEach((entry) => {
      entry.cancelled = true;
      if (entry.stompSub) {
        try {
          entry.stompSub.unsubscribe();
        } catch (_) {}
        entry.stompSub = null;
      }
    });
    this.listeners.clear();

    this.subscriptions.forEach((sub) => {
      try {
        sub.unsubscribe();
      } catch (_) {}
    });
    this.subscriptions.clear();

    if (this.client) {
      this.client.deactivate();
      this.client = null;
    }
    this.connected = false;
    this.currentRoom = null;
    this.currentToken = null;
    this.onConnectCallback = null;
    this.onErrorCallback = null;
    this.onDisconnectCallback = null;
  }
}

export const socketService = new SocketService();
export default socketService;
