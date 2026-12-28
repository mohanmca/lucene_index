import { afterEach, beforeEach, expect, test } from 'bun:test';
import { readDraft, writeDraft, type Draft } from '../src/drafts';

const draft = (text: string, was: string | null = null): Draft => ({ text, was, kind: 'idea', status: '', tags: 'a, b' });

const stored = new Map<string, string>();

beforeEach(() => {
    stored.clear();
    Object.defineProperty(globalThis, 'localStorage', { configurable: true, value: {
        getItem: (key: string) => stored.get(key) ?? null,
        setItem: (key: string, value: string) => stored.set(key, value),
        removeItem: (key: string) => stored.delete(key),
    } });
});
afterEach(() => Reflect.deleteProperty(globalThis, 'localStorage'));

test('new and existing notes have drafts of their own', () => {
    writeDraft(null, draft('new'));
    writeDraft('/a.md', draft('changed', 'old'));
    expect(readDraft(null)).toEqual(draft('new'));
    expect(readDraft('/a.md')).toEqual(draft('changed', 'old'));
    writeDraft(null, null);
    expect(readDraft(null)).toBeNull();
    expect(readDraft('/a.md')?.text).toBe('changed');
});

test('a draft from before notes had tags is still read', () => {
    stored.set('code-search.draft.', '{"text":"x","was":null}');
    expect(readDraft(null)).toEqual({ text: 'x', was: null, kind: '', status: '', tags: '' });
});

test('unusable storage does not get in the way', () => {
    stored.set('code-search.draft.', '{oops');
    expect(readDraft(null)).toBeNull();
    stored.set('code-search.draft.', '{"text": 5}');
    expect(readDraft(null)).toBeNull();
    Reflect.deleteProperty(globalThis, 'localStorage');
    expect(() => writeDraft(null, draft('x'))).not.toThrow();
    expect(readDraft(null)).toBeNull();
});
