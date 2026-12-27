const KEY = 'code-search.draft.';

/** What is being written, and for an existing note the text that the edit started from. */
export interface Draft {
    text: string;
    was: string | null;
}

/** Text that isn't saved yet survives closing the form or the browser. Without a path, it is for a new note. */
export function readDraft(path: string | null): Draft | null {
    try {
        const stored: unknown = JSON.parse(localStorage.getItem(KEY + (path ?? '')) ?? 'null');
        if (typeof stored === 'object' && stored !== null && 'text' in stored && typeof stored.text === 'string') {
            return { text: stored.text, was: 'was' in stored && typeof stored.was === 'string' ? stored.was : null };
        }
    } catch {
        // Unreadable or switched off: start afresh
    }
    return null;
}

export function writeDraft(path: string | null, draft: Draft | null): void {
    try {
        if (draft && draft.text.trim() && draft.text !== draft.was) {
            localStorage.setItem(KEY + (path ?? ''), JSON.stringify(draft));
        } else {
            localStorage.removeItem(KEY + (path ?? ''));
        }
    } catch {
        // Storage can be full or switched off; writing goes on without it
    }
}
