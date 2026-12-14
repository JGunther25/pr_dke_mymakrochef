
const API_URL = 'http://localhost:8080/api/chat';

// Schickt Nachricht, Vorrat und Tagesziele an das Java-Backend und liefert { reply, recipes, mealPlan } zurück
// mealPlan ist null, außer das Modell hat einen Essensplan erstellt: { goals, days: [{ date, meals: [{ meal, recipe }], total, leftOver }] }
export async function sendChatMessage(message, pantry, goals) {
    const response = await fetch(API_URL, {
        method: 'POST',
        credentials: 'include',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ message, pantry, goals })
    });

    if (!response.ok) {
        throw new Error(`Backend antwortet mit Status ${response.status}`);
    }

    return response.json();
}
