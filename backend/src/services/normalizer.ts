import { CATALOG, DISH_WORDS, VARIANT_GROUPS } from '../data/catalog';
import { cache } from '../lib/cache';
import { closestMatch } from '../lib/fuzzy';
import { logger } from '../lib/logger';
import { isGeminiConfigured, normalizeNames } from './gemini';

const DAY_MS = 86_400_000;

const aliasMap = new Map<string, string>();
for (const [nameEn, nameId, , , aliases] of CATALOG) {
  aliasMap.set(nameEn, nameEn);
  aliasMap.set(nameId.toLowerCase(), nameEn);
  for (const alias of aliases ?? []) aliasMap.set(alias.toLowerCase(), nameEn);
}

const clean = (name: string) => name.trim().toLowerCase().replace(/\s+/g, ' ');

export const lookupCatalog = (name: string) => aliasMap.get(clean(name));

/** The catalog name for a typed name, forgiving small typos ("telor" -> egg). */
export const lookupCatalogFuzzy = (name: string) => {
  const cleaned = clean(name);
  return aliasMap.get(cleaned) ?? closestMatch(cleaned, aliasMap);
};

const catalogByEnglish = new Map(CATALOG.map((entry) => [entry[0], entry] as const));

/** The catalog entry for an English catalog name. */
export const catalogEntry = (nameEn: string) => catalogByEnglish.get(nameEn);

/**
 * Indonesian names of the look-alikes of a scanned item, the item itself first, or an empty
 * list when it has none. [name] and [nameId] are what the scan called it.
 */
export function scanVariants(name: string, nameId?: string | null): string[] {
  const english = lookupCatalog(name) ?? (nameId ? lookupCatalog(nameId) : undefined) ?? lookupCatalogFuzzy(name);
  if (!english) return [];
  const group = VARIANT_GROUPS.find((g) => g.includes(english));
  if (!group) return [];
  return [english, ...group.filter((g) => g !== english)]
    .map((g) => catalogByEnglish.get(g)?.[1])
    .filter((n): n is string => !!n);
}

/**
 * Maps ingredient names to the English names recipe APIs expect: the local
 * catalog first, then Gemini for unknown names. Falls back to the input text
 * so a Gemini outage never blocks recipe search.
 */
export async function normalizeIngredients(names: string[]): Promise<string[]> {
  // Typos of catalog names are fixed locally, before asking Gemini.
  const typoFixed = new Map<string, string>();
  for (const n of new Set(names.map(clean))) {
    const fixed = aliasMap.has(n) ? undefined : closestMatch(n, aliasMap);
    if (fixed) typoFixed.set(n, fixed);
  }
  const unknown = [...new Set(names.map(clean))].filter(
    (n) => !aliasMap.has(n) && !typoFixed.has(n) && cache.get(`normalize:${n}`) === undefined,
  );

  if (unknown.length > 0 && isGeminiConfigured()) {
    try {
      const translated = await normalizeNames(unknown);
      for (const name of unknown) {
        const english = translated.get(name);
        if (english) cache.set(`normalize:${name}`, english, DAY_MS * 30);
      }
    } catch (err) {
      logger.warn({ err: (err as Error).message }, 'Ingredient normalisation fell back to raw names');
    }
  }

  const resolved = names
    .map(clean)
    .map((n) => aliasMap.get(n) ?? typoFixed.get(n) ?? cache.get<string>(`normalize:${n}`) ?? n);
  return [...new Set(resolved)];
}

/** Translates a free-text recipe query word by word, longest catalog phrase first. */
export function translateQuery(query: string): string {
  const words = clean(query).split(' ');
  const output: string[] = [];
  for (let i = 0; i < words.length; ) {
    let consumed = 0;
    for (let length = Math.min(3, words.length - i); length >= 1 && !consumed; length--) {
      const phrase = words.slice(i, i + length).join(' ');
      const translated =
        aliasMap.get(phrase) ??
        (length === 1 ? (DISH_WORDS[phrase] ?? closestMatch(phrase, aliasMap)) : undefined);
      if (translated) {
        output.push(translated);
        consumed = length;
      }
    }
    if (consumed === 0) {
      output.push(words[i] ?? '');
      consumed = 1;
    }
    i += consumed;
  }
  return output.join(' ').trim();
}
