import { create } from 'zustand';

export const useGameStore = create((set) => ({
  // Player session info (scoped per browser tab via sessionStorage)
  session: {
    sessionToken: sessionStorage.getItem('skribblepro_session_token') || null,
    guestId: sessionStorage.getItem('skribblepro_guest_id') || null,
    name: sessionStorage.getItem('skribblepro_name') || '',
    color: sessionStorage.getItem('skribblepro_color') || '#FF6B6B'
  },

  setSession: (sessionData) => {
    sessionStorage.setItem('skribblepro_session_token', sessionData.sessionToken);
    sessionStorage.setItem('skribblepro_guest_id', sessionData.guestId);
    sessionStorage.setItem('skribblepro_name', sessionData.name);
    sessionStorage.setItem('skribblepro_color', sessionData.color);

    set({ session: sessionData });
  },

  clearSession: () => {
    sessionStorage.removeItem('skribblepro_session_token');
    sessionStorage.removeItem('skribblepro_guest_id');
    sessionStorage.removeItem('skribblepro_name');
    sessionStorage.removeItem('skribblepro_color');

    set({
      session: { sessionToken: null, guestId: null, name: '', color: '#FF6B6B' }
    });
  },

  // Active room data
  room: null,
  setRoom: (room) => set({ room }),

  // Players in current room
  players: [],
  setPlayers: (players) =>
    set((state) => ({
      players: typeof players === 'function' ? players(state.players) : players
    })),

  // Live game state
  gameState: null,
  setGameState: (gameState) => set({ gameState }),

  // Private drawer prompt (3 choices or active secret word)
  wordPrompt: { choices: [], word: null, timeLeft: 0 },
  setWordPrompt: (wordPrompt) =>
    set({
      wordPrompt: wordPrompt || { choices: [], word: null, timeLeft: 0 }
    }),

  // Chat and guess feed
  chatMessages: [],
  addChatMessage: (message) =>
    set((state) => ({
      chatMessages: [...state.chatMessages.slice(-99), message]
    })),
  clearChatMessages: () => set({ chatMessages: [] })
}));
