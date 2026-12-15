const API_URL = 'http://localhost:8080/api/chat';

// So lang darf eine Nachricht sein (harness.max-message-length im Backend)
export const MAX_MESSAGE_LENGTH = 1000;

// Fehler beim Chat mit einer Art, damit das Frontend passend reagieren kann:
// 'session' (abgelaufen), 'invalid' (Nachricht abgelehnt), 'unavailable' (Server-Fehler), 'network' (nicht erreichbar)
export class ChatError extends Error {
    constructor(kind, message) {
        super(message);
        this.kind = kind;
    }
}

// Schickt Nachricht, Vorrat, Tagesziele und die letzten Nachrichten an das Java-Backend
// und liefert { reply, recipes, mealPlan } zurück.
// history: [{ role: 'user' | 'assistant', text, recipes: [{ id, name }] }], älteste zuerst
// mealPlan ist null, außer das Modell hat einen Essensplan erstellt: { goals, days: [{ date, meals: [{ meal, recipe }], total, leftOver }] }
export async function sendChatMessage(message, pantry, goals, history = []) {
    let response;
    try {
        response = await fetch(API_URL, {
            method: 'POST',
            credentials: 'include',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ message, pantry, goals, history })
        });
    } catch {
        throw new ChatError('network', 'Backend not reachable');
    }

    if (response.status === 401) {
        throw new ChatError('session', 'Session expired');
    }
    if (response.status === 400) {
        throw new ChatError('invalid', 'Message rejected');
    }
    if (!response.ok) {
        throw new ChatError('unavailable', `Backend responded with status ${response.status}`);
    }

    return response.json();
}
