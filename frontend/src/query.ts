import type { Database } from './api';

/** 'auto' matches words, and also looks for the meaning of questions and when nothing has all of the words. */
export type Mode = 'auto' | 'keyword' | 'semantic' | 'hybrid';
export type FilterName = 'type' | 'ext' | 'db' | 'table' | 'from' | 'kind' | 'tag' | 'status' | 'after' | 'before';
export type Filters = Partial<Record<FilterName, string>>;

export interface Search {
    q: string;
    mode: Mode;
    filters: Filters;
}

export const EMPTY: Search = { q: '', mode: 'auto', filters: {} };
export const FILTER_NAMES: FilterName[] = ['type', 'ext', 'db', 'table', 'from', 'kind', 'tag', 'status', 'after', 'before'];
export const TYPES: Record<string, string> = {
    code: 'Code', document: 'Documents', email: 'Email', note: 'Notes', database: 'Databases',
};
/** What a note can be. The server knows the same ones. */
export const KINDS: Record<string, string> = {
    idea: 'Idea', learning: 'Learning', solution: 'Solution', question: 'Question', decision: 'Decision',
};
export const STATUSES: Record<string, string> = { open: 'Open', answered: 'Answered' };
/** Filters that have a few fixed values, which can be suggested. */
export const CHOICES: Partial<Record<FilterName, Record<string, string>>> = { type: TYPES, kind: KINDS, status: STATUSES };

const TYPE_ALIASES: Record<string, string> = {
    code: 'code', document: 'document', documents: 'document', doc: 'document', docs: 'document',
    email: 'email', emails: 'email', mail: 'email', note: 'note', notes: 'note',
    database: 'database', databases: 'database', db: 'database',
};

/** The usable form of a typed filter value, or null if it isn't one. */
function normalize(name: FilterName, value: string): string | null {
    switch (name) {
        case 'type':
            return TYPE_ALIASES[value.toLowerCase()] ?? null;
        case 'ext':
            return /^\.?[a-z0-9]+$/i.test(value) ? value.replace('.', '').toLowerCase() : null;
        case 'from':
        case 'db':
        case 'table':
            return value || null;
        case 'kind':
        case 'status': {
            const known = value.toLowerCase();
            return Object.hasOwn(CHOICES[name] ?? {}, known) ? known : null;
        }
        case 'tag':
            return value.replace(/^#+/, '').trim().toLowerCase().replace(/\s+/g, '-') || null;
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

/** What db: or table: can be followed by. Tables of one database only, if there is one. */
export function databaseNames(name: 'db' | 'table', databases: Database[], chosen?: string): string[] {
    return name === 'db' ? databases.map(database => database.name)
        : [...new Set(databases.filter(({ name }) => !chosen || name === chosen).flatMap(({ tables }) => tables))];
}

function knownName(name: 'db' | 'table', value: string, databases: Database[]): string | null {
    return databaseNames(name, databases).find(known => known.toLowerCase() === value.toLowerCase()) ?? null;
}

/** With another database, a table that it doesn't have would only hide everything. */
export function withoutStrayTable(filters: Filters, databases: Database[]): Filters {
    const { db, table } = filters;
    const tables = databases.find(({ name }) => name === db)?.tables;
    return table && tables && !tables.includes(table) ? { ...filters, table: undefined } : filters;
}

/**
 * Takes filters such as type:code or from:"Ann Lee" out of what was typed. Anything that isn't a valid filter stays
 * in the text, because code is full of colons.
 *
 * @param databases the ones that db: and table: can name
 * @param finished whether typing is over; until then, a filter at the very end may still be incomplete
 */
export function extractFilters(input: string, finished: boolean, databases: Database[] = []): { text: string; filters: Filters } {
    const filters: Filters = {};
    const pattern = finished
        ? /(^|\s)((?:type|ext|from|kind|tag|status|after|before):|(?:db|table):\s?)("[^"]*"|[^\s"]+)(?=\s|$)/gi
        : /(^|\s)((?:type|ext|from|kind|tag|status|after|before):|(?:db|table):\s?)("[^"]*"|[^\s"]+)(?=\s)/gi;
    const text = input.replace(pattern, (whole, space: string, name: string, value: string) => {
        const key = name.replace(/:\s?$/, '').toLowerCase() as FilterName;
        const plain = value.replace(/"/g, '').trim();
        const usable = key === 'db' || key === 'table' ? knownName(key, plain, databases) : normalize(key, plain);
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
    if (search.mode !== 'auto') {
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
    return { q: params.get('q') ?? '', filters,
        mode: mode === 'keyword' || mode === 'semantic' || mode === 'hybrid' ? mode : 'auto' };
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
        case 'db': return value;
        case 'table': return `Table ${value}`;
        case 'kind': return KINDS[value] ?? value;
        case 'tag': return `#${value}`;
        case 'status': return STATUSES[value] ?? value;
        case 'from': return `From ${personName(value)}`;
        case 'after': return `Since ${value}`;
        case 'before': return `Before ${value}`;
    }
}

/** "Ann Lee" for "Ann Lee <ann@example.com>". */
export function personName(person: string): string {
    return person.replace(/\s*<[^>]*>$/, '') || person;
}
