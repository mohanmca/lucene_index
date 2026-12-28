# Code Search Engine with Lucene

A Spring Boot application that indexes and searches code repositories using Apache Lucene.
## Features

- Indexes code files from a repository
- Full-text search across code content
- Suggestions while typing, filters with counts, and a preview beside the results
- Searches Outlook email alongside code (classic Outlook on Windows)
- Searches the tables of SQLite databases, which it never changes
- Personal notes, written in the page and kept as Markdown files
- Markdown and HTML files can be read as documents, and there is a light and a dark theme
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

and open http://localhost:8080. On Windows, double-clicking `run.bat` does the same. To run the packaged jar, pass the vector flag yourself:

    java --add-modules jdk.incubator.vector --enable-native-access=ALL-UNNAMED -jar target/code-search-0.0.1-SNAPSHOT.jar

The app answers only on this computer, because it has no login. Requests from other websites are refused.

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

### SQLite databases

Give each file a name in `application.yml`:

```yaml
codesearch:
  sources:
    databases:
      - name: network-db            # lower-case letters, digits, dashes, dots and underscores
        file: C:/data/network.db
        exclude: [audit_log, users.password_hash]   # tables or single columns
        titles: [hosts.hostname]    # the column that names a row, where it isn't obvious
      - name: customer-db
        file: C:/data/customers.db
    database-refresh: 15m           # how often to look for changes
    max-rows-per-table: 100000
```

- Type `db:` to choose a database, and then `table:` for one of its tables: `db:network-db table:hosts router`.
  A space after the colon is fine. `type:database` searches all databases and nothing else.
- Each row is one result. Names of columns can be searched too. The preview shows the row as a table.
- All tables and columns are searched unless they are excluded. The `index` folder holds readable copies of the rows, so
  exclude passwords and the like, and keep that folder private. A wrong name under `exclude` gives a warning at the start.
- Rows are found by their words, not by meaning, and have no date to filter by.
- Views, virtual tables, and binary values such as images are left out. Values are cut after 20,000 characters.
- Other programs can go on using the files. If a file is missing or locked, what was indexed from it stays.

### Notes

Press `N` or **New note**, write, and save with `Ctrl+Enter`. The first line becomes the title. Closing the form without
saving keeps the text as a draft in the browser. **Edit** and **Delete** are in the preview of a note.

- Each note is a Markdown file in `codesearch.notes.folder`, by default `code-search-notes` in your user folder.
- Other programs can add, change and remove notes there; the search follows within about a minute.
- A note can have tags and a type: idea, learning, solution, question or decision. A question is open or answered.
  They are kept at the top of the file as `tags: [maven, java]`, `type: question` and `status: open`.
- Deleted notes are moved to the `.trash` folder inside it, and can be moved back by hand.
- `type:note` searches only notes. A new note is found by its words at once, and by its meaning a little later.

### Searching

- `/` or `Ctrl+K` goes to the search box; arrows, `Enter`, `Tab` and `Escape` work in suggestions and results.
- Every word has to match, in the text, the title or the tags. `"exact phrase"`, `-without` and `start*` work too. Parts of names match: `map` finds `HashMap`.
- Filters can be clicked or typed: `type:code|document|note|email|database`, `ext:java`, `from:ann`, `after:2026-01`, `before:2026-06-15`.
  For databases also `db:network-db` and `table:hosts`.
  For notes also `kind:question`, `tag:maven` and `status:open`.
- **Automatic** matches the words you typed. For a question of a few words, such as `how did I fix the missing class error`,
  and when nothing has all of the words, it also looks for the closest in meaning. **Words**, **Meaning** and **Both** always
  search in one way.
- **Preview** shows a Markdown or HTML file as a document. Scripts, images and linked files are left out, and links can't
  be followed. Search matches are marked in the source view only.
- The address holds the search and the open preview, so it can be bookmarked.

The first start reads every file; later starts only read what changed. Words are searchable first. Preparing files for
search by meaning takes much longer and continues in the background, using up to half of the processor cores.
To save time, add folders of data or generated files to `codesearch.sources.exclude`.

### API

| Request | Answer |
|---|---|
| `GET /search?q=&type=&ext=&from=&kind=&tag=&status=&db=&table=&after=&before=&mode=` | Results with snippets, and filter values with counts. `mode` is `auto` (default), `keyword`, `semantic` or `hybrid`; the answer says which one was used |
| `GET /suggest?q=` | People, code symbols, notes, files, rows and emails |
| `GET /databases` | The databases and their tables |
| `GET /document?path=&q=` | An indexed file, note, email or row in full, with the positions of matches |
| `POST /notes` | Saves `{"text": "…", "kind": "idea", "status": null, "tags": ["…"]}` as a new note and answers with its path. Only `text` is needed |
| `PUT /notes?path=` | Changes a note: like a new one, with the text before the change as `was`. Answers 409 if the note is no longer like that. Without `tags`, the tags, type and status stay |
| `DELETE /notes?path=` | Moves a note to the trash |

### Frontend development

In `frontend/`: `bun install`, then `bun run dev` rebuilds `static/script.js` on every change.
`bun run check` type-checks and `bun test` runs the tests. Don't edit `static/script.js`; it is generated.
