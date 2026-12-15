// Speichert den Chat im Browser, damit er ein Neuladen der Seite übersteht,
// und baut daraus den Verlauf, den das Backend für Rückfragen bekommt.

const STORAGE_KEY = 'mymakrochef-chat';

// So viele Nachrichten bleiben im Browser gespeichert
const MAX_STORED = 50;

// So viele frühere Nachrichten gehen an das Backend (es nimmt höchstens 10)
const MAX_HISTORY = 10;

export const GREETING = { sender: 'bot', text: 'Hi! 👋 What would you like to cook today?' };

export function loadChat() {
    try {
        const saved = JSON.parse(localStorage.getItem(STORAGE_KEY));
        return Array.isArray(saved) && saved.length > 0 ? saved : [GREETING];
    } catch {
        return [GREETING];
    }
}

export function saveChat(messages) {
    try {
        localStorage.setItem(STORAGE_KEY, JSON.stringify(messages.slice(-MAX_STORED)));
    } catch {
        // ohne localStorage (oder wenn er voll ist) geht der Chat trotzdem, nur ohne Speichern
    }
}

// Beim Abmelden löschen, damit die nächste Person am selben Browser den Chat nicht sieht
export function clearChat() {
    try {
        localStorage.removeItem(STORAGE_KEY);
    } catch {
        // nichts zu tun
    }
}

// Die gezeigten Rezepte einer Antwort: Karten und alle Rezepte eines Essensplans, jedes nur einmal
function shownRecipes(message) {
    const recipes = [
        ...(message.recipes ?? []),
        ...(message.mealPlan?.days ?? []).flatMap(day => day.meals.map(meal => meal.recipe))
    ];
    const byId = new Map(recipes.filter(Boolean).map(recipe => [recipe.id, { id: recipe.id, name: recipe.name }]));
    return [...byId.values()];
}

// Die letzten Nachrichten für das Backend, ohne Begrüßung und ohne Fehlermeldungen
export function toHistory(messages) {
    return messages
        .filter(message => message !== GREETING && message.text !== GREETING.text && !message.error)
        .slice(-MAX_HISTORY)
        .map(message => message.sender === 'user'
            ? { role: 'user', text: message.text }
            : { role: 'assistant', text: message.text, recipes: shownRecipes(message) });
}
