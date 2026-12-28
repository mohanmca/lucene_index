import { useEffect, useLayoutEffect, useMemo, useRef, useState } from 'preact/hooks';
import { deleteNote, openDocument, type IndexedDocument } from './api';
import { Marked } from './Marked';
import type { Editing } from './NoteForm';
import { formatOf, prefersRendered, rememberRendered, renderDocument } from './previewFormat';
import { KINDS } from './query';
import { RenderedPreview } from './RenderedPreview';
import { describe } from './Results';
import { formatDate, lineNumbers, rangesWithin } from './text';
import type { ColorScheme } from './theme';

interface Props {
    path: string;
    line: number | null;
    /** Whether a line of the source was asked for, which shows the source whatever the preference. */
    source: boolean;
    q: string;
    scheme: ColorScheme;
    /** Goes up when notes changed, so that what is shown may be out of date. */
    revision: number;
    onEdit: (note: Editing) => void;
    onDeleted: () => void;
    onClose: () => void;
}

/** Part of the content, with the matches in it. */
function Part({ doc, start, end }: { doc: IndexedDocument; start: number; end: number }) {
    return <Marked text={doc.content.slice(start, end)} ranges={rangesWithin(doc.highlights, start, end)} />;
}

export function Preview({ path, line, source, q, scheme, revision, onEdit, onDeleted, onClose }: Props) {
    const [doc, setDoc] = useState<IndexedDocument | null>(null);
    const [error, setError] = useState(false);
    const [match, setMatch] = useState(0);
    const [copied, setCopied] = useState(false);
    const [rendering, setRendering] = useState(() => ({
        markdown: prefersRendered('markdown'), html: prefersRendered('html'),
    }));
    const [deleting, setDeleting] = useState<'asked' | 'failed' | null>(null);
    const [sourceLeft, setSourceLeft] = useState(false);
    const body = useRef<HTMLDivElement>(null);
    // Where the source was left when switching to the rendered page
    const position = useRef<{ doc: IndexedDocument; line: number | null; top: number; left: number } | null>(null);

    const current = doc?.path === path ? doc : null;
    const format = current && formatOf(current);
    const wanted = format !== null && rendering[format] && !(source && !sourceLeft);
    const page = useMemo(() => {
        if (!current || !format || !wanted) {
            return null;
        }
        try {
            return renderDocument(current.content, format, scheme);
        } catch (e) {
            console.warn('Could not render the preview', e);
            return null;
        }
    }, [current, format, wanted, scheme]);

    useEffect(() => setSourceLeft(false), [path, line, source]);

    useEffect(() => {
        const request = new AbortController();
        setError(false);
        setCopied(false);
        setDeleting(null);
        openDocument(path, q, request.signal).then(loaded => {
            setDoc(loaded);
            setMatch(0);
        }, () => {
            if (!request.signal.aborted) {
                setDoc(null);
                setError(true);
            }
        });
        return () => request.abort();
    }, [path, q, revision]);

    // Start at the line that was asked for, or else at the first match
    useLayoutEffect(() => {
        const box = body.current;
        if (!doc || doc.path !== path || !box || page !== null) {
            return;
        }
        const left = position.current;
        if (left?.doc === doc && left.line === line) {
            box.scrollTo(left.left, left.top);
            return;
        }
        position.current = { doc, line, top: 0, left: 0 };
        box.querySelector('mark.current')?.classList.remove('current');
        const numbers = box.querySelector<HTMLElement>('.numbers');
        if (line && numbers) {
            const lineHeight = numbers.offsetHeight / doc.content.split('\n').length;
            box.scrollTop = Math.max(0, (line - 4) * lineHeight);
        } else {
            box.scrollTop = 0;
            box.querySelector('mark')?.scrollIntoView({ block: 'center' });
        }
    }, [doc, line, page !== null]);

    function switchView() {
        if (!format) {
            return;
        }
        if (page === null && position.current && body.current) {
            position.current.top = body.current.scrollTop;
            position.current.left = body.current.scrollLeft;
        }
        setRendering({ ...rendering, [format]: !wanted });
        setSourceLeft(true);
        rememberRendered(format, !wanted);
    }

    function goTo(index: number) {
        const marks = body.current?.querySelectorAll('mark');
        if (!marks?.length) {
            return;
        }
        const next = (index + marks.length) % marks.length;
        marks.forEach((mark, i) => mark.classList.toggle('current', i === next));
        marks[next]?.scrollIntoView({ block: 'center', inline: 'nearest' });
        setMatch(next);
    }

    async function copyPath() {
        await navigator.clipboard.writeText(path);
        setCopied(true);
    }

    async function remove() {
        if (deleting !== 'asked') {
            setDeleting('asked');
            return;
        }
        try {
            await deleteNote(path);
            onDeleted();
        } catch {
            setDeleting('failed');
        }
    }

    const email = current?.category === 'email';
    const note = current?.category === 'note';
    return (
        <aside class="preview" aria-label="Preview">
            <header>
                <h2>{current?.title ?? (error ? 'Not available' : 'Loading…')}</h2>
                <div class="actions">
                    {current && page === null && current.highlights.length > 0 && <>
                        <span class="position">{match + 1} of {current.highlights.length}</span>
                        <button type="button" aria-label="Previous match" onClick={() => goTo(match - 1)}>↑</button>
                        <button type="button" aria-label="Next match" onClick={() => goTo(match + 1)}>↓</button>
                    </>}
                    {format &&
                        <button type="button" class="switch" role="switch" aria-checked={wanted} onClick={switchView}>Preview</button>}
                    {current && note && <>
                        <button type="button" onClick={() => onEdit({ path, text: current.content, info: current.note })}>Edit</button>
                        <button type="button" onClick={remove} onBlur={() => setDeleting(null)}>
                            {deleting === 'asked' ? 'Move to trash?' : 'Delete'}
                        </button>
                    </>}
                    {current && !email && !note && !current.row &&
                        <button type="button" onClick={copyPath}>{copied ? 'Copied' : 'Copy path'}</button>}
                    <button type="button" aria-label="Close preview" onClick={onClose}>×</button>
                </div>
                {deleting === 'failed' && <p role="alert">The note wasn’t deleted. Check that the app is running, then try again.</p>}
                {current && (
                    <p>
                        {email ? `${current.person} · ${formatDate(current.date ?? '', true)} · ${current.folder}`
                            : current.note ? <span title={current.path}>{[KINDS[current.note.kind ?? ''],
                                describe(current.note), formatDate(current.date ?? '')].filter(Boolean).join(' · ')}</span>
                            : current.row ? `${current.row.database} · ${current.row.table}`
                            : <><code>{current.path}</code> · {formatDate(current.date ?? '')}</>}
                    </p>
                )}
            </header>
            {current && format && page !== null && (
                <div class="page">
                    <p class="hint">
                        {format === 'html' && 'Scripts, images and linked files are left out. '}
                        {current.highlights.length > 0 && 'Turn off Preview to see search matches.'}
                    </p>
                    <RenderedPreview page={page} title={current.title} format={format} />
                </div>
            )}
            <div class="body" ref={body} tabIndex={0} hidden={page !== null}>
                {wanted && page === null && <p class="gone">This can’t be shown as a page, so here is its source.</p>}
                {error && <p class="gone">This is no longer in the index. It may have been moved or deleted.</p>}
                {current?.row && (
                    <table class="row">
                        <tbody>
                            {current.columns.map(([start, nameEnd, end]) => (
                                <tr key={start}>
                                    <th scope="row"><Part doc={current} start={start} end={nameEnd} /></th>
                                    <td><Part doc={current} start={nameEnd + 2} end={end} /></td>
                                </tr>
                            ))}
                        </tbody>
                    </table>
                )}
                {current && !current.row && (
                    <div class={`text ${current.category}`}>
                        {current.category === 'code' &&
                            <pre class="numbers" aria-hidden="true">{lineNumbers(1, current.content)}</pre>}
                        <pre class="lines"><Marked text={current.content} ranges={current.highlights} /></pre>
                    </div>
                )}
            </div>
        </aside>
    );
}
