import { useEffect, useLayoutEffect, useRef, useState } from 'preact/hooks';
import { NOTE_CHANGED, saveNote, search, type NoteInfo } from './api';
import { readDraft, writeDraft, type Draft } from './drafts';
import { renderDocument } from './previewFormat';
import { EMPTY, KINDS, STATUSES } from './query';
import { RenderedPreview } from './RenderedPreview';
import type { ColorScheme } from './theme';

/** The note to change, or null for a new one. */
export type Editing = { path: string; text: string; info: NoteInfo | null } | null;

interface Props {
    note: Editing;
    scheme: ColorScheme;
    onSaved: (path: string) => void;
    onClose: () => void;
}

function start(note: Editing): Draft {
    return {
        text: note?.text ?? '', was: note?.text ?? null,
        kind: note?.info?.kind ?? '', status: note?.info?.status ?? '', tags: note?.info?.tags.join(', ') ?? '',
    };
}

const splitTags = (tags: string) => tags.split(/[,\s]+/).filter(Boolean);

export function NoteForm({ note, scheme, onSaved, onClose }: Props) {
    const path = note?.path ?? null;
    const [draft, setDraft] = useState(() => readDraft(path) ?? start(note));
    // Two changes can come before the form is drawn again
    const latest = useRef(draft);
    const [knownTags, setKnownTags] = useState<string[]>([]);
    const [page, setPage] = useState<string | null>(null);
    const [saving, setSaving] = useState(false);
    const [problem, setProblem] = useState('');
    const dialog = useRef<HTMLDialogElement>(null);
    const input = useRef<HTMLTextAreaElement>(null);

    useLayoutEffect(() => {
        dialog.current?.showModal();
        input.current?.focus();
    }, []);

    useEffect(() => {
        const request = new AbortController();
        search({ ...EMPTY, filters: { type: 'note' } }, request.signal).then(
            found => setKnownTags(found.facets.tag.map(tag => tag.value)), () => { /* only a convenience */ });
        return () => request.abort();
    }, []);

    function change(changes: Partial<Draft>) {
        const next = { ...latest.current, ...changes };
        latest.current = next;
        const fresh = start(note);
        setDraft(next);
        writeDraft(path, JSON.stringify(next) === JSON.stringify(fresh) ? null : next);
    }

    async function save() {
        if (saving || !draft.text.trim()) {
            return;
        }
        setSaving(true);
        setProblem('');
        try {
            const saved = await saveNote(path, draft.text, draft.was, {
                kind: draft.kind || null, status: draft.status || null, tags: splitTags(draft.tags),
            });
            writeDraft(path, null);
            onSaved(saved);
        } catch (e) {
            setSaving(false);
            setProblem(e instanceof Error && e.message === NOTE_CHANGED
                ? 'This note was changed somewhere else in the meantime. Copy your text, choose Discard, then edit the note again.'
                : 'The note wasn’t saved. Your text is kept here; check that the app is running, then try again.');
        }
    }

    function discard() {
        writeDraft(path, null);
        onClose();
    }

    function switchPreview() {
        if (page !== null) {
            setPage(null);
            return;
        }
        try {
            setPage(renderDocument(draft.text, 'markdown', scheme));
        } catch {
            setProblem('This text can’t be previewed. It can still be saved.');
        }
    }

    return (
        <dialog ref={dialog} class="note-form" aria-label={note ? 'Edit note' : 'New note'}
            onCancel={event => { event.preventDefault(); onClose(); }}
            onKeyDown={event => {
                if (event.key === 'Enter' && (event.ctrlKey || event.metaKey)) {
                    event.preventDefault();
                    save();
                }
            }}>
            <header>
                <h2>{note ? 'Edit note' : 'New note'}</h2>
                <button type="button" class="switch" role="switch" aria-checked={page !== null} onClick={switchPreview}>Preview</button>
            </header>
            <textarea ref={input} aria-label="Note" value={draft.text} hidden={page !== null}
                placeholder="What do you want to remember? The first line becomes the title."
                onInput={event => change({ text: event.currentTarget.value })} />
            {page !== null && <RenderedPreview page={page} title="the note" format="markdown" />}
            <div class="note-info">
                <label>Type <select value={draft.kind} onChange={event => change({ kind: event.currentTarget.value })}>
                    <option value="">None</option>
                    {Object.entries(KINDS).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
                </select></label>
                {draft.kind === 'question' && (
                    <label>Status <select value={draft.status || 'open'}
                        onChange={event => change({ status: event.currentTarget.value })}>
                        {Object.entries(STATUSES).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
                    </select></label>
                )}
                <label class="tags">Tags <input type="text" value={draft.tags} placeholder="maven, java"
                    autocomplete="off" onInput={event => change({ tags: event.currentTarget.value })} /></label>
                {knownTags.filter(tag => !splitTags(draft.tags.toLowerCase()).includes(tag)).slice(0, 5).map(tag => (
                    <button key={tag} type="button" title={`Add the tag ${tag}`}
                        onClick={() => change({ tags: [...splitTags(draft.tags), tag].join(', ') })}>#{tag}</button>
                ))}
            </div>
            {problem && <p class="problem" role="alert">{problem}</p>}
            <footer>
                <span>Markdown works. Closing keeps your text as a draft.</span>
                <button type="button" onClick={discard}>Discard</button>
                <button type="button" onClick={onClose}>Close</button>
                <button type="button" class="primary" disabled={saving || !draft.text.trim()} onClick={save}>
                    {saving ? 'Saving…' : 'Save'} <kbd>Ctrl+Enter</kbd>
                </button>
            </footer>
        </dialog>
    );
}
