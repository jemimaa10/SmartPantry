import { Router } from 'express';
import { z } from 'zod';
import { ingredientSearchText } from '../data/catalog';
import { cache } from '../lib/cache';
import { AppError, notFound } from '../lib/errors';
import { matchesQuery } from '../lib/fuzzy';
import { prisma } from '../lib/prisma';
import { lookupCatalog } from '../services/normalizer';
import { lookupProduct } from '../services/openFoodFacts';
import { currentUser, requireAuth } from '../middleware/auth';
import { parseBody, parseQuery } from '../middleware/validate';

export const ingredientsRouter = Router();
ingredientsRouter.use(requireAuth);

const withCategory = { category: true } as const;

ingredientsRouter.get('/categories', async (_req, res) => {
  res.json(await prisma.ingredientCategory.findMany({ orderBy: { sortOrder: 'asc' } }));
});

ingredientsRouter.get('/', async (req, res) => {
  const userId = currentUser(req);
  const { q, category, limit } = parseQuery(
    z.object({
      q: z.string().trim().max(80).optional(),
      category: z.string().trim().max(60).optional(),
      limit: z.coerce.number().int().min(1).max(100).default(20),
    }),
    req,
  );

  const ingredients = await prisma.ingredient.findMany({
    where: {
      OR: [{ createdById: null }, { createdById: userId }],
      ...(category ? { category: { slug: category } } : {}),
    },
    include: withCategory,
    orderBy: { nameId: 'asc' },
    ...(q ? {} : { take: limit }),
  });
  if (!q) return void res.json(ingredients);

  // The ingredient's own name beats its aliases, and an exact match beats a typo:
  // "telor" lists Telur before Mi, whose alias "mi telur" also matches.
  const needle = q.toLowerCase();
  const rank = (i: (typeof ingredients)[number]) => {
    const name = `${i.nameId} ${i.nameEn}`.toLowerCase();
    if (name.includes(needle)) return 0;
    if (matchesQuery(name, needle)) return 1;
    if (i.searchText.includes(needle)) return 2;
    return matchesQuery(i.searchText, needle) ? 3 : null;
  };
  const ranked = ingredients
    .map((i) => ({ i, r: rank(i) }))
    .filter((x): x is { i: (typeof ingredients)[number]; r: number } => x.r !== null)
    .sort((a, b) => a.r - b.r);
  res.json(ranked.slice(0, limit).map((x) => x.i));
});

const BARCODE_TTL_MS = 7 * 86_400_000;

/** First catalog entry any candidate name maps to, trying singular forms too. */
function catalogMatch(candidates: string[]): string | undefined {
  for (const candidate of candidates) {
    const forms = [candidate, candidate.replace(/es$/i, ''), candidate.replace(/s$/i, '')];
    for (const form of forms) {
      const english = lookupCatalog(form);
      if (english) return english;
    }
  }
  return undefined;
}

/** Product details for a scanned barcode, with the catalog ingredient it most likely is. */
ingredientsRouter.get('/barcode/:code', async (req, res) => {
  const code = req.params.code;
  if (!/^\d{8,14}$/.test(code)) throw new AppError(400, 'INVALID_BARCODE', 'Kode barcode tidak valid.');
  const product = await cache.getOrSet(`barcode:${code}`, BARCODE_TTL_MS, () => lookupProduct(code));
  if (!product) {
    throw new AppError(404, 'PRODUCT_NOT_FOUND', 'Produk tidak ditemukan. Isi nama bahan secara manual.');
  }
  const english = catalogMatch(product.candidates);
  const ingredient = english
    ? await prisma.ingredient.findFirst({ where: { nameEn: english, createdById: null }, include: withCategory })
    : null;
  const { candidates: _candidates, ...details } = product;
  res.json({ ...details, ingredient });
});

const ingredientBody = z.object({
  nameEn: z.string().trim().toLowerCase().min(1).max(120),
  nameId: z.string().trim().min(1).max(120),
  categorySlug: z.string().trim().max(60).default('other'),
  defaultUnit: z.string().trim().min(1).max(30).default('pcs'),
});

async function categoryId(slug: string): Promise<number> {
  const category = await prisma.ingredientCategory.findUnique({ where: { slug } });
  if (!category) throw new AppError(400, 'UNKNOWN_CATEGORY', 'Kategori tidak dikenal.');
  return category.id;
}

ingredientsRouter.post('/', async (req, res) => {
  const userId = currentUser(req);
  const { categorySlug, ...body } = parseBody(ingredientBody, req);
  const created = await prisma.ingredient.create({
    data: {
      ...body,
      aliases: [],
      searchText: ingredientSearchText(body.nameEn, body.nameId),
      categoryId: await categoryId(categorySlug),
      createdById: userId,
      scope: userId,
    },
    include: withCategory,
  });
  res.status(201).json(created);
});

async function ownedIngredient(id: string, userId: string) {
  const ingredient = await prisma.ingredient.findFirst({ where: { id, createdById: userId } });
  if (!ingredient) throw notFound('Bahan');
  return ingredient;
}

ingredientsRouter.put('/:id', async (req, res) => {
  const ingredient = await ownedIngredient(req.params.id, currentUser(req));
  const { categorySlug, ...body } = parseBody(ingredientBody.partial(), req);
  const updated = await prisma.ingredient.update({
    where: { id: ingredient.id },
    data: {
      ...body,
      searchText: ingredientSearchText(body.nameEn ?? ingredient.nameEn, body.nameId ?? ingredient.nameId),
      ...(categorySlug ? { categoryId: await categoryId(categorySlug) } : {}),
    },
    include: withCategory,
  });
  res.json(updated);
});

ingredientsRouter.delete('/:id', async (req, res) => {
  const ingredient = await ownedIngredient(req.params.id, currentUser(req));
  const inUse = await prisma.pantryItem.count({ where: { ingredientId: ingredient.id } });
  if (inUse > 0) throw new AppError(409, 'INGREDIENT_IN_USE', 'Bahan masih ada di pantry.');
  await prisma.ingredient.delete({ where: { id: ingredient.id } });
  res.status(204).end();
});
