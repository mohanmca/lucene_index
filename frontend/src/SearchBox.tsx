import { useEffect, useRef, useState } from 'preact/hooks';
import { suggest, type Suggestion } from './api';
import { extractFilters, filterLabel, FILTER_NAMES, personName, TYPES, type FilterName, type Search } from './query';
import { recentSearches } from './recent';
import { isTyping } from './text';

type Option =
    | { group: 'Recent'; label: string; run: string }
    | { group: 'Filters' | 'People'; label: string; detail?: string; filter: [FilterName, string] }
    | { group: 'Code' | 'Notes' | 'Files' | 'Email'; label: string; detail: string; path: string; line: number | null };

interface Props {
    search: Search;
    onSearch: (search: Search) => void;
    onOpen: (path: string, line: number | null) => void;
    onLeaveDown: () => void;
}

const WAIT_MS = 80;

function toOption(suggestion: Suggestion): Option {
    const { kind, label, detail, path, line } = suggestion;
    if (kind === 'person') {
        return { group: 'People', label: personName(label), detail: label, filter: ['from', label] };
    }
    const group = kind === 'symbol' ? 'Code' : kind === 'note' ? 'Notes' : kind === 'file' ? 'Files' : 'Email';
    return { group, label, detail: detail ?? '', path: path ?? '', line };
}

/** Suggestions that don't need the server. */
function localOptions(text: string): Option[] {
    const typed = text.trim().toLowerCase();
    const typeStart = /(?:^|\s)type:(\S*)$/i.exec(text)?.[1]?.toLowerCase();
    if (typeStart !== undefined) {
        return Object.entries(TYPES)
            .filter(([value]) => value.startsWith(typeStart))
            .map(([value, label]) => ({ group: 'Filters', label, detail: `type:${value}`, filter: ['type', value] }));
    }
    return recentSearches()
        .filter(q => q.toLowerCase().includes(typed) && q.toLowerCase() !== typed)
        .slice(0, typed ? 3 : 8)
        .map(q => ({ group: 'Recent', label: q, run: q }));
}

export function SearchBox({ search, onSearch, onOpen, onLeaveDown }: Props) {
    const [text, setText] = useState(search.q);
    const [open, setOpen] = useState(false);
    const [active, setActive] = useState(-1);
    const [suggestions, setSuggestions] = useState<Suggestion[]>([]);
    const input = useRef<HTMLInputElement>(null);

    useEffect(() => setText(search.q), [search.q]);

    useEffect(() => {
        const focus = (event: KeyboardEvent) => {
            if ((event.key === '/' && !isTyping(event)) || (event.key.toLowerCase() === 'k' && (event.ctrlKey || event.metaKey))) {
                event.preventDefault();
                input.current?.focus();
                input.current?.select();
            }
        };
        document.addEventListener('keydown', focus);
        return () => document.removeEventListener('keydown', focus);
    }, []);

    // After from:, only people make sense
    const from = /(?:^|\s)from:"?([^"\s]*)$/i.exec(text)?.[1];
    const asked = from ?? (/(?:^|\s)type:\S*$/i.test(text) ? '' : text.trim());

    useEffect(() => {
        if (!open || !asked) {
            setSuggestions([]);
            return;
        }
        const request = new AbortController();
        const timer = setTimeout(() => {
            suggest(asked, request.signal).then(setSuggestions, () => { /* typing goes on without suggestions */ });
        }, WAIT_MS);
        return () => {
            clearTimeout(timer);
            request.abort();
        };
    }, [asked, open]);

    const options = [
        ...(from === undefined ? localOptions(text) : []),
        ...suggestions.filter(s => from === undefined || s.kind === 'person').map(toOption),
    ];
    const shown = open && options.length > 0;
    const current = active < options.length ? active : -1;

    function close() {
        setOpen(false);
        setActive(-1);
    }

    function submit() {
        const { text: q, filters } = extractFilters(text, true);
        close();
        setText(q.trim());
        onSearch({ ...search, q: q.trim(), filters: { ...search.filters, ...filters } });
    }

    function type(value: string) {
        const { text: rest, filters } = extractFilters(value, false);
        setText(rest);
        setOpen(true);
        setActive(-1);
        if (Object.keys(filters).length) {
            onSearch({ ...search, filters: { ...search.filters, ...filters } });
        }
    }

    function choose(option: Option) {
        close();
        if ('run' in option) {
            setText(option.run);
            onSearch({ ...search, q: option.run });
        } else if ('filter' in option) {
            const [name, value] = option.filter;
            // What was typed led to this filter, so the filter replaces it
            const rest = /(?:^|\s)(?:from|type):\S*$/i.test(text) ? text.replace(/(?:^|\s)\S+$/, '') : '';
            setText(rest);
            onSearch({ ...search, q: rest.trim(), filters: { ...search.filters, [name]: value } });
        } else {
            onOpen(option.path, option.line);
        }
    }

    function keyDown(event: KeyboardEvent) {
        const option = options[current];
        if (event.key === 'ArrowDown' && !shown) {
            event.preventDefault();
            onLeaveDown();
        } else if (event.key === 'ArrowDown') {
            event.preventDefault();
            setActive(current + 1 < options.length ? current + 1 : -1);
        } else if (event.key === 'ArrowUp' && shown) {
            event.preventDefault();
            setActive(current >= 0 ? current - 1 : options.length - 1);
        } else if (event.key === 'Enter') {
            event.preventDefault();
            shown && option ? choose(option) : submit();
        } else if (event.key === 'Tab' && shown && option && 'filter' in option) {
            event.preventDefault();
            choose(option);
        } else if (event.key === 'Escape') {
            close();
        } else if (event.key === 'Backspace' && !text) {
            const last = FILTER_NAMES.filter(name => search.filters[name]).at(-1);
            if (last) {
                onSearch({ ...search, filters: { ...search.filters, [last]: undefined } });
            }
        }
    }

    return (
        <div class="search-box">
            <div class="search-field" onClick={() => input.current?.focus()}>
                {FILTER_NAMES.map(name => {
                    const value = search.filters[name];
                    return value && (
                        <button key={name} type="button" class="chip" title={`Remove filter ${name}:${value}`}
                            onClick={() => onSearch({ ...search, filters: { ...search.filters, [name]: undefined } })}>
                            {filterLabel(name, value)}<span aria-hidden="true">×</span>
                        </button>
                    );
                })}
                <input ref={input} type="text" value={text} placeholder="Search code, documents, notes and email"
                    role="combobox" aria-label="Search" aria-expanded={shown} aria-controls="suggestions"
                    aria-autocomplete="list" aria-activedescendant={current >= 0 ? `option-${current}` : undefined}
                    autocomplete="off" spellcheck={false}
                    onInput={event => type(event.currentTarget.value)}
                    onFocus={() => setOpen(true)} onBlur={close} onKeyDown={keyDown} />
                <kbd>/</kbd>
            </div>
            <ul id="suggestions" class="suggestions" role="listbox" aria-label="Suggestions" hidden={!shown}>
                {options.map((option, i) => (
                    <li key={`${option.group}-${option.label}-${i}`} id={`option-${i}`} role="option"
                        aria-selected={i === current} data-first={option.group !== options[i - 1]?.group}
                        // Before the input loses focus and closes the list
                        onMouseDown={event => { event.preventDefault(); choose(option); }}>
                        <span class="group">{option.group}</span>
                        <span class="label">{option.label}</span>
                        <span class="detail">{'detail' in option ? option.detail : ''}</span>
                        <kbd>{'filter' in option ? 'Tab' : 'Enter'}</kbd>
                    </li>
                ))}
            </ul>
        </div>
    );
}
