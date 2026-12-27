const KEY = 'code-search.recent';
const LIMIT = 8;

/** Recent searches stay in this browser. */
export function recentSearches(): string[] {
    try {
        const stored: unknown = JSON.parse(localStorage.getItem(KEY) ?? '[]');
        return Array.isArray(stored) ? stored.filter(item => typeof item === 'string') : [];
    } catch {
        return [];
    }
}

export function remember(q: string): void {
    if (!q) {
        return;
    }
    try {
        localStorage.setItem(KEY, JSON.stringify([q, ...recentSearches().filter(item => item !== q)].slice(0, LIMIT)));
    } catch {
        // Storage can be full or switched off; searching works without it
    }
}
