import { fetchWithRetry, UpstreamError } from '../lib/http';

export interface BarcodeProduct {
  code: string;
  name: string;
  brand: string | null;
  quantity: number | null;
  unit: string | null;
  imageUrl: string | null;
  /** Names worth trying against the ingredient catalog, most specific first. */
  candidates: string[];
}

interface OffProduct {
  product_name?: string;
  product_name_id?: string;
  product_name_en?: string;
  generic_name?: string;
  generic_name_en?: string;
  brands?: string;
  product_quantity?: number | string;
  product_quantity_unit?: string;
  image_small_url?: string;
  categories_tags?: string[];
}

const FIELDS = [
  'product_name', 'product_name_id', 'product_name_en', 'generic_name', 'generic_name_en', 'brands',
  'product_quantity', 'product_quantity_unit', 'image_small_url', 'categories_tags',
].join(',');

const UNIT_NAMES: Record<string, string> = { g: 'gram', kg: 'kg', ml: 'ml', l: 'liter', cl: 'ml' };

const text = (value?: string) => value?.trim() || undefined;

/** Looks a barcode up on Open Food Facts. Returns null for unknown products. */
export async function lookupProduct(code: string): Promise<BarcodeProduct | null> {
  const url = `https://world.openfoodfacts.org/api/v2/product/${code}.json?fields=${FIELDS}`;
  let response: Response;
  try {
    // Open Food Facts asks API clients to identify themselves.
    response = await fetchWithRetry(url, {
      service: 'openfoodfacts',
      headers: { 'User-Agent': 'SmartPantryAI/1.0' },
      retries: 1,
    });
  } catch (err) {
    if (err instanceof UpstreamError && err.status === 404) return null;
    throw err;
  }

  const body = (await response.json()) as { status?: number; product?: OffProduct };
  const product = body.product;
  if (body.status !== 1 || !product) return null;

  const name =
    text(product.product_name_id) ?? text(product.product_name) ?? text(product.product_name_en) ?? text(product.generic_name);
  if (!name) return null;

  const rawQuantity = Number(product.product_quantity);
  const rawUnit = product.product_quantity_unit?.toLowerCase();
  const hasQuantity = Number.isFinite(rawQuantity) && rawQuantity > 0 && rawUnit !== undefined && rawUnit in UNIT_NAMES;
  const categories = (product.categories_tags ?? [])
    .filter((t) => t.startsWith('en:'))
    .map((t) => t.slice(3).replace(/-/g, ' '))
    .reverse();

  return {
    code,
    name,
    brand: text(product.brands?.split(',')[0]) ?? null,
    quantity: hasQuantity ? (rawUnit === 'cl' ? rawQuantity * 10 : rawQuantity) : null,
    unit: hasQuantity ? (UNIT_NAMES[rawUnit] ?? null) : null,
    imageUrl: text(product.image_small_url) ?? null,
    candidates: [
      ...[product.generic_name_en, product.generic_name, product.product_name_en, name].flatMap((n) => text(n) ?? []),
      ...categories,
    ],
  };
}
