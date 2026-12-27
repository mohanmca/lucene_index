import { afterEach, expect, test } from 'bun:test';
import { JSDOM } from 'jsdom';
import { formatOf, prefersRendered, rememberRendered, renderDocument, type Format } from '../src/previewFormat';

const view = new JSDOM('').window;

function render(content: string, format: Format) {
    const page = renderDocument(content, format, 'dark', view);
    return { page, doc: new JSDOM(page).window.document };
}

afterEach(() => Reflect.deleteProperty(globalThis, 'localStorage'));

test('only Markdown and HTML files have a rendered view', () => {
    expect(formatOf({ path: 'C:\\a\\README.MD', category: 'document' })).toBe('markdown');
    expect(formatOf({ path: '/a/index.html', category: 'code' })).toBe('html');
    expect(formatOf({ path: '/a/notes.txt', category: 'document' })).toBeNull();
    expect(formatOf({ path: '/a/html', category: 'code' })).toBeNull();
    expect(formatOf({ path: 'outlook:A1.html', category: 'email' })).toBeNull();
});

test('the choice is kept for each format, and is off without storage', () => {
    expect(prefersRendered('html')).toBe(false);
    rememberRendered('html', true);

    const stored = new Map<string, string>();
    Object.defineProperty(globalThis, 'localStorage', { configurable: true, value: {
        getItem: (key: string) => stored.get(key) ?? null,
        setItem: (key: string, value: string) => stored.set(key, value),
    } });
    rememberRendered('markdown', true);
    expect(prefersRendered('markdown')).toBe(true);
    expect(prefersRendered('html')).toBe(false);
    rememberRendered('markdown', false);
    expect(prefersRendered('markdown')).toBe(false);
});

test('Markdown becomes a document', () => {
    const { doc, page } = render('## Start\n\n- one\n- **two**\n\n| a | b |\n|---|---|\n| 1 | 2 |\n\n```js\nif (a  <  b) {}\n```\n> said', 'markdown');
    expect(doc.querySelector('h2')?.textContent).toBe('Start');
    expect(doc.querySelectorAll('li')).toHaveLength(2);
    expect(doc.querySelector('strong')?.textContent).toBe('two');
    expect(doc.querySelectorAll('td')).toHaveLength(2);
    expect(doc.querySelector('pre code')?.textContent).toBe('if (a  <  b) {}\n');
    expect(doc.querySelector('blockquote')).not.toBeNull();
    expect(page).toContain('color-scheme: dark');
});

test('HTML inside Markdown stays text', () => {
    const { doc } = render('<b onclick="x()">hi</b> <script>alert(1)</script>', 'markdown');
    expect(doc.querySelector('b, script')).toBeNull();
    expect(doc.body.textContent).toContain('<b onclick="x()">hi</b>');
});

test('links and images show what they are, but lead nowhere', () => {
    for (const { doc } of [render('[docs](https://example.com/a) ![logo](https://example.com/l.png)', 'markdown'),
        render('<a href="https://example.com/a">docs</a><img src="https://example.com/l.png" alt="logo">', 'html')]) {
        expect(doc.querySelector('a')?.outerHTML).toBe('<a title="https://example.com/a">docs</a>');
        expect(doc.querySelector('img')).toBeNull();
        expect(doc.body.textContent).toContain('[logo]');
    }
});

test('HTML keeps its look and loses everything active', () => {
    const { page, doc } = render(`<!DOCTYPE html><html><head><title>T</title><base href="https://evil.test/">
        <meta http-equiv="refresh" content="0;url=https://evil.test/"><link rel="stylesheet" href="https://evil.test/a.css">
        <style>.box { color: red }</style><script src="https://evil.test/a.js"></script></head>
        <body class="dark" onload="x()"><div class="box" style="margin: 1px" onclick="x()">Hello</div>
        <a href="javascript:x()">run</a><iframe src="https://evil.test/"></iframe><object data="x"></object><embed src="x">
        <form action="https://evil.test/"><input name="q"><button formaction="https://evil.test/">Go</button></form>
        <svg><image href="https://evil.test/i.png"/><use href="https://evil.test/i.svg#a"/><script>x()</script></svg>
        <video src="https://evil.test/v"></video><table background="https://evil.test/b"><tr><td>cell</td></tr></table>
        <noscript><img src="https://evil.test/n"></noscript><template><img src=x onerror=x()></template></body></html>`, 'html');
    expect(page).not.toContain('evil.test');
    expect(page).not.toMatch(/\son\w+=|javascript:/i);
    expect(doc.querySelector('script, iframe, object, embed, base, link, form, input, img, video, [href], [src]')).toBeNull();
    expect(doc.querySelectorAll('meta[http-equiv]')).toHaveLength(1);
    expect(doc.querySelector('.box')?.getAttribute('style')).toContain('margin: 1px');
    expect(doc.querySelectorAll('style')[1]?.textContent).toContain('.box { color: red }');
    expect(doc.body.className).toBe('dark');
    expect(doc.body.textContent).toContain('cell');
});

test('the policy comes before anything from the file', () => {
    const { page, doc } = render('<head><style>a{}</style></head>x', 'html');
    expect(page).toStartWith('<!DOCTYPE html><html><head><meta http-equiv="Content-Security-Policy" content="default-src \'none\';');
    expect(doc.head.firstElementChild?.getAttribute('http-equiv')).toBe('Content-Security-Policy');
});

test('odd files still give a page', () => {
    for (const content of ['', 'just text', '<p>open', '\u0000<<<>>>', '<!-- only a comment -->']) {
        expect(render(content, 'html').doc.body).not.toBeNull();
        expect(render(content, 'markdown').doc.body).not.toBeNull();
    }
});
