const KEY = 'code-search.draft.';

/** What is being written, and for an existing note the text that the edit started from. */
export interface Draft {
    text: string;
    was: string | null;
    kind: string;
    status: string;
    /** As typed: separated by commas or spaces. */
    tags: string;
}

/** Text that isn't saved yet survives closing the form or the browser. Without a path, it is for a new note. */
export function readDraft(path: string | null): Draft | null {
    try {
        const stored: unknown = JSON.parse(localStorage.getItem(KEY + (path ?? '')) ?? 'null');
        if (typeof stored === 'object' && stored !== null && 'text' in stored && typeof stored.text === 'string') {
            const known = stored as Record<string, unknown>;
            const word = (name: string) => typeof known[name] === 'string' ? known[name] : '';
            return {
                text: stored.text, was: typeof known.was === 'string' ? known.was : null,
                kind: word('kind'), status: word('status'), tags: word('tags'),
            };
        }
    } catch {
        // Unreadable or switched off: start afresh
    }
    return null;
}

/** @param draft null to forget it */
export function writeDraft(path: string | null, draft: Draft | null): void {
    try {
        if (draft) {
            localStorage.setItem(KEY + (path ?? ''), JSON.stringify(draft));
        } else {
            localStorage.removeItem(KEY + (path ?? ''));
        }
    } catch {
        // Storage can be full or switched off; writing goes on without it
    }
}
