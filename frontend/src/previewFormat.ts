import createDOMPurify, { type WindowLike } from 'dompurify';
import MarkdownIt from 'markdown-it';
import type { ColorScheme } from './theme';

export type Format = 'markdown' | 'html';

const PREFERENCE = 'code-search.rendered.';

/** How a file can be shown other than as its source, or null if it can't. */
export function formatOf(file: { path: string; category: string }): Format | null {
    if (file.category === 'email') {
        return null;
    }
    const extension = /\.(md|html)$/i.exec(file.path)?.[1]?.toLowerCase();
    return extension === 'md' ? 'markdown' : extension === 'html' ? 'html' : null;
}

export function prefersRendered(format: Format): boolean {
    try {
        return localStorage.getItem(PREFERENCE + format) === 'on';
    } catch {
        return false;
    }
}

export function rememberRendered(format: Format, on: boolean): void {
    try {
        localStorage.setItem(PREFERENCE + format, on ? 'on' : 'off');
    } catch {
        // Storage can be full or switched off; the choice then lasts until the preview is closed
    }
}

// Blocks scripts and everything that would be loaded, including by CSS, whatever gets past the sanitizer
const POLICY = "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'";

const LINKING = ['href', 'xlink:href', 'src', 'srcset', 'action', 'formaction', 'background', 'poster', 'ping', 'target'];

const MARKDOWN_STYLE = `
body { margin: 0; padding: 16px 20px 32px; background: light-dark(#fff, #1b2027); color: light-dark(#17202a, #e4e9ee);
    font: 15px/1.6 "Segoe UI Variable Text", "Segoe UI", system-ui, sans-serif; overflow-wrap: break-word; }
body > * { max-width: 75ch; }
body > :first-child { margin-top: 0; }
h1, h2, h3, h4, h5, h6 { line-height: 1.3; margin: 1.5em 0 .5em; }
h1 { font-size: 1.7em; } h2 { font-size: 1.35em; } h3 { font-size: 1.15em; } h4, h5, h6 { font-size: 1em; }
a { color: light-dark(#0a6c74, #5cc3cb); text-decoration: underline; }
code, pre { font: 13px/1.55 "Cascadia Code", "Cascadia Mono", Consolas, ui-monospace, monospace; }
code { background: light-dark(#eef2f5, #232a33); padding: 1px 4px; border-radius: 4px; }
pre { background: light-dark(#f4f6f8, #14181d); padding: 12px; border-radius: 6px; overflow-x: auto; }
pre code { background: none; padding: 0; }
blockquote { margin: 1em 0; padding-left: 14px; border-left: 3px solid light-dark(#dce2e8, #2d3641); color: light-dark(#56636f, #9aa7b4); }
table { display: block; width: max-content; max-width: 100%; overflow-x: auto; border-collapse: collapse; }
th, td { border: 1px solid light-dark(#dce2e8, #2d3641); padding: 5px 10px; text-align: left; vertical-align: top; }
hr { border: 0; border-top: 1px solid light-dark(#dce2e8, #2d3641); margin: 2em 0; }`;

/**
 * A complete page for a sandboxed frame. The content comes from indexed files and is not trusted:
 * it is sanitized here, and the frame allows neither scripts nor loading anything.
 */
export function renderDocument(content: string, format: Format, scheme: ColorScheme, view: WindowLike = window): string {
    const purifier = createDOMPurify(view);
    if (!purifier.isSupported) {
        throw new Error('This browser cannot clean up HTML');
    }
    const source = format === 'markdown' ? new MarkdownIt({ html: false }).render(content) : content;
    // The result belongs to a document that is never shown, so nothing in it loads or runs
    const root = purifier.sanitize(source, {
        WHOLE_DOCUMENT: true,
        RETURN_DOM: true,
        FORBID_TAGS: ['form'],
    }) as HTMLElement;
    const page = root.ownerDocument;

    root.querySelectorAll('input, select, textarea, datalist, audio, video, source, track').forEach(e => e.remove());
    root.querySelectorAll('img, image').forEach(image => {
        const text = page.createElement('span');
        text.textContent = image.getAttribute('alt') ? `[${image.getAttribute('alt')}]` : '';
        image.replaceWith(text);
    });
    for (const element of [root, ...root.querySelectorAll('*')]) {
        // Shows where a link leads, though it can't be followed
        const target = element.localName === 'a' ? element.getAttribute('href') : null;
        LINKING.forEach(name => element.removeAttribute(name));
        if (target) {
            element.setAttribute('title', target);
        }
    }

    const head = root.querySelector('head');
    if (!head) {
        throw new Error('The page has no head');
    }
    // HTML files are mostly designed for a white page, so only Markdown follows the theme
    const style = format === 'markdown' ? `:root { color-scheme: ${scheme}; }${MARKDOWN_STYLE}` : ':root { background: #fff; }';
    head.insertAdjacentHTML('afterbegin',
        `<meta http-equiv="Content-Security-Policy" content="${POLICY}"><meta charset="utf-8"><style>${style}</style>`);
    return `<!DOCTYPE html>${root.outerHTML}`;
}
