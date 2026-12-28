import { toParams, type Search } from './query';
import type { Range } from './text';

export interface NoteInfo {
    kind: string | null;
    status: string | null;
    tags: string[];
}

/** Where a row comes from. */
export interface RowInfo {
    database: string;
    table: string;
}

/** A database that can be searched, with its tables. */
export interface Database {
    name: string;
    tables: string[];
}

interface Item {
    path: string;
    title: string;
    category: 'code' | 'document' | 'email' | 'note' | 'database';
    extension: string | null;
    person: string | null;
    folder: string | null;
    /** Rows have none. */
    date: string | null;
    attachments: string[];
    note: NoteInfo | null;
    row: RowInfo | null;
}

export interface Result extends Item {
    titleHighlights: Range[];
    snippet: { line: number; text: string; highlights: Range[] };
    matchedIn: ('name' | 'content' | 'tags' | 'meaning')[];
}

export interface Facet {
    value: string;
    count: number | null;
}

export interface SearchResponse {
    total: number;
    results: Result[];
    facets: Record<'category' | 'extension' | 'person' | 'kind' | 'tag' | 'status' | 'database' | 'table', Facet[]>;
    /** How the search was done, which mode=auto leaves to the server. */
    mode: 'keyword' | 'semantic' | 'hybrid';
    indexing: boolean;
}

export interface IndexedDocument extends Item {
    /** For a row, where the name of each column starts and ends in the content, and where its value ends. */
    columns: [start: number, nameEnd: number, end: number][];
    content: string;
    highlights: Range[];
}

export interface Suggestion {
    kind: 'person' | 'symbol' | 'note' | 'file' | 'row' | 'email';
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
export async function saveNote(path: string | null, text: string, was: string | null, info: NoteInfo): Promise<string> {
    const response = path === null
        ? await send('/notes', 'POST', { text, ...info })
        : await send(`/notes?${new URLSearchParams({ path })}`, 'PUT', { text, was, ...info });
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

export function listDatabases(): Promise<Database[]> {
    return get('/databases', new AbortController().signal);
}

export function openDocument(path: string, q: string, signal: AbortSignal): Promise<IndexedDocument> {
    return get(`/document?${new URLSearchParams({ path, q })}`, signal);
}
