# Code Search Engine with Lucene

A Spring Boot application that indexes and searches code repositories using Apache Lucene.
## Features

- Indexes code files from a repository
- Full-text search across code content
- Suggestions while typing, filters with counts, and a preview beside the results
- Searches Outlook email alongside code (classic Outlook on Windows)
- Semantic search: finds code by meaning, using Lucene vectors and a model that runs inside the app
- Web-based search interface
## Technologies Used

- **Spring Boot** - Application framework
- **Apache Lucene** - Search engine library
- **Thymeleaf** - Template engine (for web interface)
- **TypeScript** and **Preact**, built with **Bun** - Frontend, in `frontend/`
- **Java Vector API** - Speeds up Lucene's vector search
- **bge-small-en-v1.5** - Embedding model, run in-process with ONNX Runtime

## Getting Started

### Prerequisites

- Java 25 or higher
- Maven 3.6.3 or higher
- Bun 1.5 or higher
- Git (for cloning repository)

### Installation

1. Clone the repository:

### Running

List the folders to index under `codesearch.sources.folders` in `src/main/resources/application.yml`, then:

    mvn spring-boot:run

and open http://localhost:8080. To run the packaged jar, pass the vector flag yourself:

    java --add-modules jdk.incubator.vector --enable-native-access=ALL-UNNAMED -jar target/code-search-0.0.1-SNAPSHOT.jar

The app answers only on this computer, because it has no login.

With the packaged jar, put an `application.yml` next to it to change settings without rebuilding.

### Outlook email

Works with classic Outlook, for the Windows user who runs the app. It only reads mail. Turn it on in `application.yml`:

```yaml
codesearch:
  sources:
    outlook:
      enabled: true
      folders:          # these two are the default
        - inbox
        - sentitems
        - Inbox/Projects
      since: 365d       # how far back to go
      refresh: 15m      # how often to look for changes
```

On a new machine, first check that Outlook can be read. This prints folder names and counts, but no mail:

    powershell -ExecutionPolicy RemoteSigned -File src/main/resources/scripts/outlook-classic.ps1 -Folders "inbox;sentitems"

- Run the app as the signed-in user, not as a Windows service or as administrator.
- The `index` folder holds readable copies of the mail. Keep it private.
- Turning Outlook off removes its mail from the index at the next start.

### Searching

- `/` or `Ctrl+K` goes to the search box; arrows, `Enter`, `Tab` and `Escape` work in suggestions and results.
- Every word has to match. `"exact phrase"`, `-without` and `start*` work too. Parts of names match: `map` finds `HashMap`.
- Filters can be clicked or typed: `type:code|document|email`, `ext:java`, `from:ann`, `after:2026-01`, `before:2026-06-15`.
- **Words** matches what you typed, **Meaning** finds the closest in meaning, and **Both** merges the two.
- The address holds the search and the open preview, so it can be bookmarked.

The first start reads every file; later starts only read what changed. Words are searchable first. Preparing files for
search by meaning takes much longer and continues in the background, using up to half of the processor cores.
To save time, add folders of data or generated files to `codesearch.sources.exclude`.

### API

| Request | Answer |
|---|---|
| `GET /search?q=&type=&ext=&from=&after=&before=&mode=` | Results with snippets, and filter values with counts. `mode` is `keyword` (default), `semantic` or `hybrid` |
| `GET /suggest?q=` | People, code symbols, files and emails |
| `GET /document?path=&q=` | An indexed file or email in full, with the positions of matches |

### Frontend development

In `frontend/`: `bun install`, then `bun run dev` rebuilds `static/script.js` on every change.
`bun run check` type-checks and `bun test` runs the tests. Don't edit `static/script.js`; it is generated.
