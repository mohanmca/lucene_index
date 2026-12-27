export type Mode = 'keyword' | 'semantic' | 'hybrid';
export type FilterName = 'type' | 'ext' | 'from' | 'after' | 'before';
export type Filters = Partial<Record<FilterName, string>>;

export interface Search {
    q: string;
    mode: Mode;
    filters: Filters;
}

export const EMPTY: Search = { q: '', mode: 'keyword', filters: {} };
export const FILTER_NAMES: FilterName[] = ['type', 'ext', 'from', 'after', 'before'];
export const TYPES: Record<string, string> = { code: 'Code', document: 'Documents', email: 'Email', note: 'Notes' };

const TYPE_ALIASES: Record<string, string> = {
    code: 'code', document: 'document', documents: 'document', doc: 'document', docs: 'document',
    email: 'email', emails: 'email', mail: 'email', note: 'note', notes: 'note',
};

/** The usable form of a typed filter value, or null if it isn't one. */
function normalize(name: FilterName, value: string): string | null {
    switch (name) {
        case 'type':
            return TYPE_ALIASES[value.toLowerCase()] ?? null;
        case 'ext':
            return /^\.?[a-z0-9]+$/i.test(value) ? value.replace('.', '').toLowerCase() : null;
        case 'from':
            return value || null;
        case 'after':
        case 'before': {
            const match = /^(\d{4})(?:-(\d{2}))?(?:-(\d{2}))?$/.exec(value);
            if (!match) {
                return null;
            }
            const day = `${match[1]}-${match[2] ?? '01'}-${match[3] ?? '01'}`;
            const date = new Date(`${day}T00:00:00Z`);
            // Rejects days such as 2026-02-31, which would otherwise roll over
            return !isNaN(date.getTime()) && date.toISOString().startsWith(day) ? day : null;
        }
    }
}

/**
 * Takes filters such as type:code or from:"Ann Lee" out of what was typed. Anything that isn't a valid filter stays
 * in the text, because code is full of colons.
 *
 * @param finished whether typing is over; until then, a filter at the very end may still be incomplete
 */
export function extractFilters(input: string, finished: boolean): { text: string; filters: Filters } {
    const filters: Filters = {};
    const pattern = finished
        ? /(^|\s)(type|ext|from|after|before):("[^"]*"|[^\s"]+)(?=\s|$)/gi
        : /(^|\s)(type|ext|from|after|before):("[^"]*"|[^\s"]+)(?=\s)/gi;
    const text = input.replace(pattern, (whole, space: string, name: string, value: string) => {
        const key = name.toLowerCase() as FilterName;
        const usable = normalize(key, value.replace(/"/g, '').trim());
        if (usable === null) {
            return whole;
        }
        filters[key] = usable;
        return space;
    });
    return { text: Object.keys(filters).length ? text.replace(/\s+/g, ' ').trimStart() : input, filters };
}

export function isEmpty(search: Search): boolean {
    return !search.q && Object.keys(search.filters).length === 0;
}

export function toParams(search: Search): URLSearchParams {
    const params = new URLSearchParams();
    if (search.q) {
        params.set('q', search.q);
    }
    for (const name of FILTER_NAMES) {
        const value = search.filters[name];
        if (value) {
            params.set(name, value);
        }
    }
    if (search.mode !== 'keyword') {
        params.set('mode', search.mode);
    }
    return params;
}

export function fromParams(params: URLSearchParams): Search {
    const filters: Filters = {};
    for (const name of FILTER_NAMES) {
        const value = normalize(name, params.get(name) ?? '');
        if (value) {
            filters[name] = value;
        }
    }
    const mode = params.get('mode');
    return { q: params.get('q') ?? '', mode: mode === 'semantic' || mode === 'hybrid' ? mode : 'keyword', filters };
}

export function withFilter(search: Search, name: FilterName, value: string | undefined): Search {
    const filters = { ...search.filters };
    if (value) {
        filters[name] = value;
    } else {
        delete filters[name];
    }
    return { ...search, filters };
}

export function filterLabel(name: FilterName, value: string): string {
    switch (name) {
        case 'type': return TYPES[value] ?? value;
        case 'ext': return `.${value}`;
        case 'from': return `From ${personName(value)}`;
        case 'after': return `Since ${value}`;
        case 'before': return `Before ${value}`;
    }
}

/** "Ann Lee" for "Ann Lee <ann@example.com>". */
export function personName(person: string): string {
    return person.replace(/\s*<[^>]*>$/, '') || person;
}
