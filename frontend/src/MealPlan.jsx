import { useState } from 'react';
import RecipeCard from './RecipeCard';
import './MealPlan.css';

const MACROS = [
    { key: 'protein', label: 'Protein' },
    { key: 'carbs', label: 'Carbs' },
    { key: 'fat', label: 'Fat' }
];

// "2026-12-15" als lokales Datum lesen; new Date("2026-12-15") wäre UTC und könnte einen Tag verrutschen
function parseDate(isoDate) {
    const [year, month, day] = isoDate.split('-').map(Number);
    return new Date(year, month - 1, day);
}

function shortDate(isoDate) {
    return parseDate(isoDate).toLocaleDateString('en-GB', { weekday: 'short', day: 'numeric', month: 'short' });
}

function longDate(isoDate) {
    return parseDate(isoDate).toLocaleDateString('en-GB', { weekday: 'long', day: 'numeric', month: 'long' });
}

function capitalize(text) {
    return text.charAt(0).toUpperCase() + text.slice(1);
}

function round(value) {
    return value == null ? '–' : Math.round(value);
}

// Wie viel vom Tagesziel erreicht ist; über 100 % wird der Balken orange
function GoalBar({ label, unit, total, goal }) {
    if (goal == null || goal <= 0) {
        return null;
    }
    const percent = Math.round((total / goal) * 100);
    const over = total > goal;
    return (
        <div className="goal-bar">
            <div className="goal-bar-label">
                <span>{label}</span>
                <span className={over ? 'over' : ''}>
                    {round(total)} / {round(goal)} {unit}
                </span>
            </div>
            <div
                className="goal-bar-track"
                role="progressbar"
                aria-label={`${label}: ${percent} % of goal`}
                aria-valuenow={percent}
                aria-valuemin={0}
                aria-valuemax={100}
            >
                <div
                    className={`goal-bar-fill ${over ? 'over' : ''}`}
                    style={{ width: `${Math.min(percent, 100)}%` }}
                />
            </div>
        </div>
    );
}

// Eine Mahlzeit: kompakte Zeile, die sich zur vollen Rezeptkarte aufklappen lässt
function PlannedMeal({ entry }) {
    const recipe = entry.recipe;
    return (
        <details className="planned-meal">
            <summary>
                <span className="meal-label">{capitalize(entry.meal)}</span>
                <span className="meal-name">{recipe.name}</span>
                <span className="meal-kcal">{round(recipe.calories)} kcal</span>
            </summary>
            <RecipeCard recipe={recipe} />
        </details>
    );
}

// Essensplan aus dem Chat: bei mehreren Tagen oben die Tage zum Umschalten, darunter der gewählte Tag
export default function MealPlan({ plan }) {
    const [selected, setSelected] = useState(0);
    const days = plan.days;
    const day = days[Math.min(selected, days.length - 1)];
    const goals = plan.goals ?? {};
    const caloriesLeft = day.leftOver?.calories;

    return (
        <section className="meal-plan" aria-label="Meal plan">
            <div className="meal-plan-header">
                <h3>{days.length === 1 ? 'Your meal plan' : `Your ${days.length}-day meal plan`}</h3>
            </div>

            {days.length > 1 && (
                <div className="day-tabs" role="tablist" aria-label="Days">
                    {days.map((item, index) => (
                        <button
                            key={item.date}
                            type="button"
                            role="tab"
                            aria-selected={index === selected}
                            className={`day-tab ${index === selected ? 'active' : ''}`}
                            onClick={() => setSelected(index)}
                        >
                            <span className="day-tab-date">{shortDate(item.date)}</span>
                            <span className="day-tab-kcal">{round(item.total?.calories)} kcal</span>
                        </button>
                    ))}
                </div>
            )}

            <div className="plan-day" role={days.length > 1 ? 'tabpanel' : undefined}>
                <div className="plan-day-title">
                    <h4>{longDate(day.date)}</h4>
                    {caloriesLeft != null && (
                        <span className={`left-badge ${caloriesLeft < 0 ? 'over' : ''}`}>
                            {caloriesLeft < 0
                                ? `${round(-caloriesLeft)} kcal over goal`
                                : `${round(caloriesLeft)} kcal left`}
                        </span>
                    )}
                </div>

                <div className="goal-bars">
                    <GoalBar label="Calories" unit="kcal" total={day.total?.calories} goal={goals.calories} />
                    {MACROS.map(macro => (
                        <GoalBar
                            key={macro.key}
                            label={macro.label}
                            unit="g"
                            total={day.total?.[macro.key]}
                            goal={goals[macro.key]}
                        />
                    ))}
                </div>

                <div className="planned-meals">
                    {day.meals.map(entry => (
                        <PlannedMeal key={`${day.date}-${entry.meal}`} entry={entry} />
                    ))}
                </div>
            </div>
        </section>
    );
}
