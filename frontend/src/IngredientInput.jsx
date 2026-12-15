import { useId, useState } from 'react';
import './IngredientInput.css';

const MAX_SUGGESTIONS = 8;

// Zutaten aus dem Vorrat, bei denen ein Wort mit query beginnt ("to" -> tomato, tomato paste).
// Namen, die selbst mit query beginnen, kommen zuerst, danach kürzere vor längeren.
function matchingItems(items, query) {
    const prefix = query.trim().toLowerCase();
    if (!prefix) {
        return [];
    }
    return items
        .filter(item => item.name.toLowerCase().split(/\s+/).some(word => word.startsWith(prefix))
            || item.name.toLowerCase().startsWith(prefix))
        .sort((a, b) => {
            const aStarts = a.name.toLowerCase().startsWith(prefix) ? 0 : 1;
            const bStarts = b.name.toLowerCase().startsWith(prefix) ? 0 : 1;
            return aStarts - bStarts || a.name.length - b.name.length || a.name.localeCompare(b.name);
        })
        .slice(0, MAX_SUGGESTIONS);
}

function amountText(item) {
    return item.amount === null || item.amount === '' ? 'enough' : `${item.amount} ${item.unit}`;
}

// Eingabefeld für eine Zutat. Sobald ein Buchstabe getippt ist, zeigt es passende Zutaten,
// die schon im Vorrat sind, mit ihrer Menge, damit dieselbe Zutat nicht doppelt angelegt wird.
export default function IngredientInput({ value, onChange, pantryItems = [], placeholder, required }) {
    const [open, setOpen] = useState(false);
    const [highlighted, setHighlighted] = useState(-1);
    const listId = useId();

    const suggestions = matchingItems(pantryItems, value);
    const showList = open && suggestions.length > 0;

    function handleChange(text) {
        onChange(text);
        setOpen(true);
        setHighlighted(-1);
    }

    function choose(item) {
        onChange(item.name);
        setOpen(false);
        setHighlighted(-1);
    }

    function handleKeyDown(event) {
        if (!showList) {
            return;
        }

        if (event.key === 'ArrowDown') {
            event.preventDefault();
            setHighlighted(index => (index + 1) % suggestions.length);
        } else if (event.key === 'ArrowUp') {
            event.preventDefault();
            setHighlighted(index => (index <= 0 ? suggestions.length - 1 : index - 1));
        } else if (event.key === 'Enter' && highlighted >= 0) {
            // Enter übernimmt den markierten Vorschlag, statt das Formular abzuschicken
            event.preventDefault();
            choose(suggestions[highlighted]);
        } else if (event.key === 'Escape') {
            setOpen(false);
        }
    }

    return (
        <div className="ingredient-input">
            <input
                placeholder={placeholder}
                value={value}
                onChange={event => handleChange(event.target.value)}
                onKeyDown={handleKeyDown}
                onFocus={() => setOpen(true)}
                onBlur={() => setOpen(false)}
                required={required}
                autoComplete="off"
                role="combobox"
                aria-expanded={showList}
                aria-controls={listId}
                aria-autocomplete="list"
                aria-activedescendant={highlighted >= 0 ? `${listId}-${highlighted}` : undefined}
            />

            {showList && (
                <ul className="ingredient-suggestions" id={listId} role="listbox">
                    {suggestions.map((item, index) => (
                        <li
                            key={item.id ?? item.name}
                            id={`${listId}-${index}`}
                            role="option"
                            aria-selected={index === highlighted}
                            className={index === highlighted ? 'highlighted' : undefined}
                            // mousedown statt click, damit das Feld den Fokus nicht vorher verliert
                            onMouseDown={event => {
                                event.preventDefault();
                                choose(item);
                            }}
                            onMouseEnter={() => setHighlighted(index)}
                        >
                            <span>{item.name}</span>
                            <span className="in-pantry">{amountText(item)}</span>
                        </li>
                    ))}
                </ul>
            )}
        </div>
    );
}
