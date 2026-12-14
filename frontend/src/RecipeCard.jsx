// Eine Rezeptkarte mit Nährwerten, Zutaten, Schritten und fehlenden Zutaten
export default function RecipeCard({ recipe }) {
    return (
        <article className="recipe">
            <h3>{recipe.name}</h3>

            <p className="calories">
                {recipe.calories} kcal per serving
            </p>

            <div className="macro-values">
                <span> {recipe.protein} g protein</span>
                <span> {recipe.carbs} g carbs</span>
                <span> {recipe.fat} g fat</span>
            </div>

            <h4>Ingredients</h4>
            <ul>
                {recipe.ingredients.map(ingredient => (
                    <li key={ingredient}>{ingredient}</li>
                ))}
            </ul>

            {recipe.steps && recipe.steps.length > 0 && (
                <>
                    <h4>Directions</h4>
                    <ol className="steps">
                        {recipe.steps.map((step, index) => (
                            <li key={index}>{step}</li>
                        ))}
                    </ol>
                </>
            )}

            {recipe.missingIngredients.length > 0 && (
                <p className="missing">
                    Missing ingredients: {' '}
                    {recipe.missingIngredients.join(', ')}
                </p>
            )}

            {recipe.sourceUrl && (
                <a
                    href={recipe.sourceUrl}
                    target="_blank"
                    rel="noopener noreferrer"
                >
                    View original recipe
                </a>
            )}
        </article>
    );
}
