import { toParams, type Search } from './query';
import type { Range } from './text';

interface Item {
    path: string;
    title: string;
    category: 'code' | 'document' | 'email';
    extension: string | null;
    person: string | null;
    folder: string | null;
    date: string;
    attachments: string[];
}

export interface Result extends Item {
    titleHighlights: Range[];
    snippet: { line: number; text: string; highlights: Range[] };
    matchedIn: ('name' | 'content' | 'meaning')[];
}

export interface Facet {
    value: string;
    count: number | null;
}

export interface SearchResponse {
    total: number;
    results: Result[];
    facets: { category: Facet[]; extension: Facet[]; person: Facet[] };
    indexing: boolean;
}

export interface IndexedDocument extends Item {
    content: string;
    highlights: Range[];
}

export interface Suggestion {
    kind: 'person' | 'symbol' | 'file' | 'email';
    label: string;
    detail: string | null;
    path: string | null;
    line: number | null;
}

async function get<T>(url: string, signal: AbortSignal): Promise<T> {
    const response = await fetch(url, { signal });
    if (!response.ok) {
        throw new Error(`The server answered with status ${response.status}`);
    }
    return await response.json() as T;
}

export function search(what: Search, signal: AbortSignal): Promise<SearchResponse> {
    return get(`/search?${toParams(what)}`, signal);
}

export function suggest(q: string, signal: AbortSignal): Promise<Suggestion[]> {
    return get(`/suggest?${new URLSearchParams({ q })}`, signal);
}

export function openDocument(path: string, q: string, signal: AbortSignal): Promise<IndexedDocument> {
    return get(`/document?${new URLSearchParams({ path, q })}`, signal);
}
