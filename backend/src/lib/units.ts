/**
 * Unit conversion for pantry quantities. Recipe APIs use English units while
 * the app offers Indonesian ones, so both spellings map to one base unit per
 * dimension. Units that cannot be compared (a pinch, a can) convert to null.
 */
type Dimension = 'mass' | 'volume' | 'count' | 'clove' | 'bunch';

const UNITS: Record<string, [Dimension, number]> = {};

function define(dimension: Dimension, factor: number, names: string[]) {
  for (const name of names) UNITS[name] = [dimension, factor];
}

define('mass', 1, ['g', 'gr', 'gram', 'grams', 'gramm']);
define('mass', 1000, ['kg', 'kilo', 'kilogram', 'kilograms']);
define('mass', 28.35, ['oz', 'ounce', 'ounces']);
define('mass', 453.6, ['lb', 'lbs', 'pound', 'pounds']);
define('volume', 1, ['ml', 'milliliter', 'milliliters', 'millilitre', 'millilitres']);
define('volume', 1000, ['l', 'liter', 'liters', 'litre', 'litres']);
define('volume', 240, ['cup', 'cups', 'gelas']);
define('volume', 15, ['tbsp', 'tbs', 'tablespoon', 'tablespoons', 'sdm']);
define('volume', 5, ['tsp', 'teaspoon', 'teaspoons', 'sdt']);
define('count', 1, ['', 'pcs', 'pc', 'piece', 'pieces', 'buah', 'butir', 'biji', 'whole', 'large', 'medium', 'small', 'serving', 'servings']);
define('clove', 1, ['clove', 'cloves', 'siung']);
define('bunch', 1, ['bunch', 'bunches', 'ikat']);

const lookup = (unit: string | null | undefined) => UNITS[(unit ?? '').trim().toLowerCase().replace(/\.$/, '')];

/** Converts an amount between units of the same dimension, or returns null. */
export function convertUnit(amount: number, from: string | null | undefined, to: string | null | undefined): number | null {
  const source = lookup(from);
  const target = lookup(to);
  if (!source || !target || source[0] !== target[0]) return null;
  return (amount * source[1]) / target[1];
}

export const roundQuantity = (value: number) => Math.round(value * 100) / 100;
