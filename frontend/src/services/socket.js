import { Client } from '@stomp/stompjs';

class SocketService {
  constructor() {
    this.client = null;
    this.subscriptions = new Map();
    this.connected = false;
    this.currentRoom = null;
    this.currentToken = null;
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
    if (this.client && this.client.active) {
      if (this.currentRoom === roomCode && this.currentToken === token) {
        if (onConnect && this.connected) onConnect();
        return;
      }
      this.disconnect();
    }

    this.currentRoom = roomCode;
    this.currentToken = token;

    const brokerURL = this.getBrokerUrl(token, roomCode);

    this.client = new Client({
      brokerURL,
      reconnectDelay: 3000,
      heartbeatIncoming: 10000,
      heartbeatOutgoing: 10000,
      onConnect: (receipt) => {
        this.connected = true;
        if (onConnect) onConnect(receipt);
      },
      onStompError: (frame) => {
        console.error('[STOMP Error]', frame.headers['message'], frame.body);
        if (onError) onError(frame);
      },
      onWebSocketClose: (event) => {
        this.connected = false;
        if (onDisconnect) onDisconnect(event);
      }
    });

    this.client.activate();
  }

  subscribe(topic, callback) {
    if (!this.client) return null;

    if (this.connected && this.client.connected) {
      const sub = this.client.subscribe(topic, (message) => {
        try {
          const data = JSON.parse(message.body);
          callback(data);
        } catch (e) {
          callback(message.body);
        }
      });
      this.subscriptions.set(topic, sub);
      return sub;
    }

    const previousOnConnect = this.client.onConnect;
    this.client.onConnect = (receipt) => {
      if (previousOnConnect) previousOnConnect(receipt);
      const sub = this.client.subscribe(topic, (message) => {
        try {
          const data = JSON.parse(message.body);
          callback(data);
        } catch (e) {
          callback(message.body);
        }
      });
      this.subscriptions.set(topic, sub);
    };

    return {
      unsubscribe: () => {
        const sub = this.subscriptions.get(topic);
        if (sub) {
          sub.unsubscribe();
          this.subscriptions.delete(topic);
        }
      }
    };
  }

  send(destination, body = {}) {
    if (this.client && this.client.connected) {
      this.client.publish({
        destination,
        body: typeof body === 'string' ? body : JSON.stringify(body)
      });
    } else {
      console.warn('[STOMP] Cannot send message, client not connected:', destination);
    }
  }

  unsubscribe(topic) {
    const sub = this.subscriptions.get(topic);
    if (sub) {
      sub.unsubscribe();
      this.subscriptions.delete(topic);
    }
  }

  disconnect() {
    if (this.client) {
      this.subscriptions.forEach((sub) => {
        try {
          sub.unsubscribe();
        } catch (_) {}
      });
      this.subscriptions.clear();
      this.client.deactivate();
      this.client = null;
      this.connected = false;
      this.currentRoom = null;
      this.currentToken = null;
    }
  }
}

export const socketService = new SocketService();
export default socketService;
