# Raw and rendered views for search results

**Status** — Proposed implementation plan. No application changes are included in this document.

## Goal

When someone opens a search result, let them read Markdown as a document or inspect HTML as a static page. A single switch returns them to the exact indexed source, including search highlights. Switching views should keep the current file, query and search results open.

## User experience

Place a labeled **Preview** switch in the existing result panel header, next to **Copy path**. Keep the filename, path, date and close button visible in both views.

```text
README.md       2 of 5  [↑] [↓]   Preview [Off]   [Copy path] [×]
------------------------------------------------------------------
## Getting started
Run **Bun** to build the frontend.

README.md                         Preview [On]    [Copy path] [×]
------------------------------------------------------------------
Getting started
Run Bun to build the frontend.
```

- **Off** shows the existing raw view. Start here on first use to preserve current behavior.
- **On** renders supported files. Remember the last explicit choice for Markdown and HTML separately in local browser storage. Fall back to raw if storage is unavailable.
- An explicit jump to a source line opens raw mode at that line, even if preview is preferred. This temporary override does not change the saved preference.
- Hide the switch for unsupported types. Opening one must not reset the preference for supported files.
- Make the switch keyboard accessible, expose its checked state to screen readers and keep focus on it when switching.

## File support

| Indexed file | Preview on | Preview off |
|---|---|---|
| Markdown (`.md`) | Headings, emphasis, lists, tables, quotes, links and fenced code blocks | Original Markdown with matches |
| HTML (`.html`) | Sanitized static page with safe inline styling | HTML source with existing line numbers and matches |
| Java, JavaScript, TypeScript, Python and other code | Switch hidden. A later release could add syntax highlighting | Existing code viewer |
| Plain text, AsciiDoc and email | Switch hidden in the first release | Existing text or email viewer |

Use a case-insensitive file extension check and exclude email explicitly. HTML is currently indexed as code, so category alone cannot select the renderer. The first release does not run programs, execute page scripts, fetch external resources or serve a project's assets. Pages that depend on JavaScript or separate stylesheets may look incomplete.

## Implementation plan

### 1. Keep the existing raw viewer intact

- In `frontend/src/Preview.tsx`, add the switch and choose the view after the current document loads. Keep the existing loading, missing-document, copy-path and close behavior.
- Reuse the content returned by `GET /document` through `frontend/src/api.ts`. Switching views requires no extra request, backend change or Lucene reindex.
- Keep `frontend/src/Marked.tsx` responsible for plain text and match ranges. Do not feed highlighted markup back into a renderer.
- Keep raw scroll position and selected match when toggling. Reset both when changing files or queries. Avoid rerunning the initial line jump on every toggle.

### 2. Add Markdown rendering

- Add a Markdown parser such as `markdown-it` with embedded HTML disabled. Enable common document features including tables and fenced code.
- Render from the original indexed content. Sanitize generated markup with a maintained sanitizer such as DOMPurify before display.
- Scope typography, table overflow and code block styling to the rendered document. Preserve whitespace inside code blocks.

### 3. Isolate rendered HTML

- Treat repository content as untrusted. Sanitize HTML using an allowlist. Remove active elements, event handlers, embedded frames, forms, refresh redirects, base URLs and resource-loading attributes. Apply the same output restrictions to Markdown.
- Display the sanitized document in a separate iframe with an empty `sandbox` attribute, a descriptive title and `referrerpolicy="no-referrer"`. Do not grant script execution or same-origin access.
- Build the frame document with an application-controlled Content Security Policy before any content. Start with `default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'`. Restrict styling to app-provided CSS and permitted inline styles. Do not insert indexed HTML directly into the application DOM.
- Show link text without active external navigation and image alt text in the first release. Explain that scripts and external assets are disabled.
- If rendering fails, show the raw source with a brief notice. Never fall back to unsanitized HTML.

Implementation references include [MDN iframe sandboxing](https://developer.mozilla.org/en-US/docs/Web/HTML/Reference/Elements/iframe) and [MDN guidance on srcdoc](https://developer.mozilla.org/en-US/docs/Web/API/HTMLIFrameElement/srcdoc).

### 4. Preserve search navigation

The search API returns offsets into raw text. Markdown syntax and HTML tags disappear during rendering, so these offsets do not reliably identify visible text.

- Keep the match count, previous and next buttons, highlighting and line navigation in raw mode.
- Hide those controls in rendered mode. Provide a short hint such as “Turn off Preview to see search matches.”
- When returning to raw mode, restore the selected match and scroll position. Keep the raw viewer mounted but hidden, or explicitly save and restore its state.
- Consider visible-text highlighting and synchronized scrolling later, after defining how to handle matches inside hidden markup.

### 5. Integrate and verify

| File | Planned change |
|---|---|
| `frontend/src/Preview.tsx` | Switch, mode selection, navigation and fallback |
| `frontend/src/RenderedPreview.tsx` | New isolated document viewer |
| `frontend/src/previewFormat.ts` | New format detection, Markdown conversion and sanitization helpers |
| `frontend/package.json` and `frontend/bun.lock` | Parser, sanitizer and any required type declarations |
| `src/main/resources/static/styles.css` | Header layout, switch and frame sizing |
| `frontend/test/` | Format, preference, rendering and fallback tests |

Run `bun run check`, `bun test` and `bun run build` from `frontend/`. Build the generated browser bundle through Bun. Verify the behavior in the running app using representative indexed files.

## Acceptance checklist

- [ ] A Markdown result opens in raw mode on first use. Preview renders headings, lists, tables and fenced code correctly.
- [ ] HTML displays as a static document. The page cannot change the search application's styles or run scripts.
- [ ] In browser tests, scripts, event handlers, redirects, forms, external images and remote CSS produce no execution, navigation or external requests.
- [ ] Turning Preview off restores the exact source, match navigation, selected match and scroll position without a new document request.
- [ ] Explicit source-line jumps open the expected line. Preferences survive reopening a result and remain independent by format.
- [ ] Switching rapidly between files never displays the previous file under the new title. Unsupported files and email retain their existing behavior.
- [ ] The switch works with keyboard and screen reader controls. The header and document remain usable on narrow screens.
- [ ] Rendering errors leave the raw text accessible. Type checks, frontend tests and the production build pass.

## Later enhancements

Consider syntax highlighting for source files, a split view, rendered-text search, AsciiDoc support and opt-in local assets restricted to approved project folders. Treat running code or interactive web applications as a separate feature requiring its own isolation design.
