/**
 * Typo-tolerant matching for ingredient names, so "telor" still finds "telur".
 * Kept deliberately small: names are short, the catalog is a few hundred rows.
 */

/** Typos allowed for a word of this length: none for very short words, where one edit changes the meaning. */
export function typoAllowance(length: number): number {
  if (length < 4) return 0;
  return length < 8 ? 1 : 2;
}

/** Edit distance counting a swap of two neighbouring letters as one edit; stops early once past `max`. */
export function editDistance(a: string, b: string, max = Number.POSITIVE_INFINITY): number {
  if (a === b) return 0;
  if (Math.abs(a.length - b.length) > max) return max + 1;
  let prevPrev: number[] = [];
  let prev = Array.from({ length: b.length + 1 }, (_, j) => j);
  for (let i = 1; i <= a.length; i++) {
    const row = [i];
    let rowMin = i;
    for (let j = 1; j <= b.length; j++) {
      const cost = a[i - 1] === b[j - 1] ? 0 : 1;
      let value = Math.min((prev[j] ?? 0) + 1, (row[j - 1] ?? 0) + 1, (prev[j - 1] ?? 0) + cost);
      if (i > 1 && j > 1 && a[i - 1] === b[j - 2] && a[i - 2] === b[j - 1]) {
        value = Math.min(value, (prevPrev[j - 2] ?? 0) + 1);
      }
      row.push(value);
      rowMin = Math.min(rowMin, value);
    }
    if (rowMin > max) return max + 1;
    prevPrev = prev;
    prev = row;
  }
  return prev[b.length] ?? max + 1;
}

/**
 * Whether a typed word matches a word of the name, allowing typos. A typed word
 * shorter than the name word is compared with its start, for search-as-you-type.
 */
export function wordMatches(word: string, typed: string): boolean {
  if (word.startsWith(typed)) return true;
  const allowed = typoAllowance(typed.length);
  if (allowed === 0) return false;
  if (editDistance(word, typed, allowed) <= allowed) return true;
  if (word.length <= typed.length) return false;
  // Same start with a typo: compare against prefixes one letter shorter or longer.
  for (let length = typed.length - 1; length <= typed.length + 1; length++) {
    if (length > 0 && length < word.length && editDistance(word.slice(0, length), typed, allowed) <= allowed) {
      return true;
    }
  }
  return false;
}

const words = (text: string) => text.toLowerCase().split(/[^\p{L}\p{N}]+/u).filter(Boolean);

/** Every typed word must appear in `text`, exactly or with a small typo. */
export function matchesQuery(text: string, query: string): boolean {
  const haystack = text.toLowerCase();
  const textWords = words(haystack);
  return words(query).every((typed) => haystack.includes(typed) || textWords.some((w) => wordMatches(w, typed)));
}

/**
 * The value of the key closest to `query` within the typo allowance, or
 * undefined when nothing is close enough or two different values tie.
 */
export function closestMatch<T>(query: string, entries: Map<string, T>): T | undefined {
  const allowed = typoAllowance(query.length);
  if (allowed === 0) return undefined;
  let best: T | undefined;
  let bestDistance = allowed + 1;
  let tied = false;
  for (const [key, value] of entries) {
    const distance = editDistance(key, query, allowed);
    if (distance < bestDistance) {
      best = value;
      bestDistance = distance;
      tied = false;
    } else if (distance === bestDistance && distance <= allowed && value !== best) {
      tied = true;
    }
  }
  return bestDistance <= allowed && !tied ? best : undefined;
}
