import { toParams, type Search } from './query';
import type { Range } from './text';

interface Item {
    path: string;
    title: string;
    category: 'code' | 'document' | 'email' | 'note';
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
    kind: 'person' | 'symbol' | 'note' | 'file' | 'email';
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

export const NOTE_CHANGED = 'The note was changed in the meantime';

async function send(url: string, method: string, body?: object): Promise<Response> {
    const response = await fetch(url, {
        method, headers: body && { 'Content-Type': 'application/json' }, body: body && JSON.stringify(body),
    });
    if (!response.ok) {
        throw new Error(response.status === 409 ? NOTE_CHANGED : `The server answered with status ${response.status}`);
    }
    return response;
}

/** Saves a new note, or a changed one if it has a path. Answers with the path. */
export async function saveNote(path: string | null, text: string, was: string | null): Promise<string> {
    const response = path === null
        ? await send('/notes', 'POST', { text })
        : await send(`/notes?${new URLSearchParams({ path })}`, 'PUT', { text, was });
    return (await response.json() as { path: string }).path;
}

export async function deleteNote(path: string): Promise<void> {
    await send(`/notes?${new URLSearchParams({ path })}`, 'DELETE');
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
