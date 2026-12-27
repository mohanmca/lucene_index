import type { Format } from './previewFormat';

/** A page made by renderDocument. The empty sandbox allows no scripts, forms, links or access to this app. */
export function RenderedPreview({ page, title, format }: { page: string; title: string; format: Format }) {
    // A new frame for each page: changing the page of an existing one would add a step to the Back button
    return (
        <iframe key={page} class={`rendered ${format}`} title={`Preview of ${title}`}
            sandbox="" referrerpolicy="no-referrer" srcdoc={page} />
    );
}
