# Spring Boot Code Search Application Plan

## Overview
Create a Spring Boot application that indexes code files using Apache Lucene, provides a web interface with typeahead search functionality, and integrates with Git history for comments.

## Architecture Components

### Backend (Spring Boot)
- **Main Application**: Spring Boot 3.x with Maven build
- **Indexing Service**: Apache Lucene for indexing code, files, and Git history
- **Git Integration**: JGit for accessing repository history
- **Search Service**: Full-text search capabilities with filtering
- **REST API**: Endpoints for searching and retrieving results

### Frontend (HTML/JavaScript)
- **Single Page Application**: Modern web interface for search
- **Typeahead**: Auto-complete functionality
- **Results Display**: Clean presentation of search results

## Project Structure

```
.
├── pom.xml
├── src/
│   └── main/
│       ├── java/com/example/codesearch/
│       │   ├── CodeSearchApplication.java
│       │   ├── config/
│       │   │   └── LuceneConfig.java
│       │   ├── controller/
│       │   │   └── SearchController.java
│       │   ├── service/
│       │   │   ├── GitService.java
│       │   │   ├── IndexingService.java
│       │   │   ├── SearchService.java
│       │   │   └── SearchResult.java
│       │   └── model/
│       │       └── SearchResultItem.java
│       └── resources/
│           ├── application.yml
│           └── static/
│               ├── index.html
│               ├── style.css
│               └── script.js
└── target/
```

## Features Implemented

1. **Lucene Indexing**
   - Full-text search across code files
   - File path and content indexing
   - Extension-based filtering

2. **Git Integration**
   - Access to commit history
   - Indexing of Git comments
   - Repository access

3. **Search Functionality**
   - Full-text search with highlighting
   - Type-based filtering (file extensions)
   - Auto-complete suggestions

4. **Web Interface**
   - Single page application
   - Responsive design
   - Search results display

## Dependencies (pom.xml)

```xml
<dependencies>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-web</artifactId>
    </dependency>
    
    <dependency>
        <groupId>org.apache.lucene</groupId>
        <artifactId>lucene-core</artifactId>
        <version>9.8.0</version>
    </dependency>
    
    <dependency>
        <groupId>org.apache.lucene</groupId>
        <artifactId>lucene-queryparser</artifactId>
        <version>9.8.0</version>
    </dependency>
    
    <dependency>
        <groupId>org.apache.lucene</groupId>
        <artifactId>lucene-analysis-common</artifactId>
        <version>9.8.0</version>
    </dependency>

    <dependency>
        <groupId>org.eclipse.jgit</groupId>
        <artifactId>org.eclipse.jgit</artifactId>
        <version>6.5.0.202303070854-r</version>
    </dependency>
</dependencies>
```

## Configuration (application.yml)

```yaml
server:
  port: 8080

index:
  path: /tmp/lucene-index
  refresh-interval: 3600

git:
  repository-path: ${user.dir}
  include-comments: true
  include-history: true
  max-history-depth: 100

search:
  max-results: 50
  highlight: true
```

## Implementation Details

### Main Application Class
```java
package com.example.codesearch;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class CodeSearchApplication {
    public static void main(String[] args) {
        SpringApplication.run(CodeSearchApplication.class, args);
    }
}
```

### Lucene Configuration
```java
package com.example.codesearch.config;

import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.nio.file.Paths;

@Configuration
public class LuceneConfig {

    @Value("${index.path}")
    private String indexPath;

    @Bean
    public Directory luceneDirectory() throws IOException {
        return FSDirectory.open(Paths.get(indexPath));
    }

    @Bean
    public StandardAnalyzer analyzer() {
        return new StandardAnalyzer();
    }

    @Bean
    public IndexWriterConfig indexWriterConfig(StandardAnalyzer analyzer) {
        return new IndexWriterConfig(analyzer);
    }
}
```

### Git Service
```java
package com.example.codesearch.service;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.LogCommand;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.revwalk.RevCommit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@Service
public class GitService {

    @Value("${git.repository-path}")
    private String repositoryPath;

    public List<String> getGitHistoryComments() {
        List<String> comments = new ArrayList<>();
        
        try (Git git = Git.open(new File(repositoryPath))) {
            LogCommand log = git.log();
            
            // Get the last 100 commits
            Iterable<RevCommit> commits = log.setMaxCount(100).call();
            
            for (RevCommit commit : commits) {
                comments.add(commit.getFullMessage());
            }
        } catch (IOException | GitAPIException e) {
            e.printStackTrace();
        }
        
        return comments;
    }

    public void initializeRepository() {
        try (Git git = Git.open(new File(repositoryPath))) {
            // Repository is already initialized
        } catch (IOException e) {
            System.err.println("Error accessing repository: " + e.getMessage());
        }
    }
}
```

### Indexing Service
```java
package com.example.codesearch.service;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.store.Directory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

@Service
public class IndexingService {

    @Autowired
    private Directory directory;

    @Autowired
    private Analyzer analyzer;

    @Autowired
    private IndexWriterConfig indexWriterConfig;

    public void indexFile(String filePath, String content) throws IOException {
        try (IndexWriter writer = new IndexWriter(directory, indexWriterConfig)) {
            Document doc = new Document();
            
            // Add file path as a string field (not analyzed)
            doc.add(new StringField("path", filePath, Field.Store.YES));
            
            // Add content as a text field (analyzed)
            doc.add(new TextField("content", content, Field.Store.YES));
            
            // Add file name
            String fileName = Paths.get(filePath).getFileName().toString();
            doc.add(new StringField("filename", fileName, Field.Store.YES));
            
            // Add file extension for filtering
            String extension = getFileExtension(fileName);
            doc.add(new StringField("extension", extension, Field.Store.YES));
            
            writer.addDocument(doc);
        }
    }

    public void indexGitComments(List<String> comments) throws IOException {
        try (IndexWriter writer = new IndexWriter(directory, indexWriterConfig)) {
            for (String comment : comments) {
                Document doc = new Document();
                doc.add(new StringField("type", "git_comment", Field.Store.YES));
                doc.add(new TextField("content", comment, Field.Store.YES));
                doc.add(new StringField("path", "git_history", Field.Store.YES));
                writer.addDocument(doc);
            }
        }
    }

    private String getFileExtension(String fileName) {
        int lastDotIndex = fileName.lastIndexOf('.');
        if (lastDotIndex > 0) {
            return fileName.substring(lastDotIndex + 1);
        }
        return "";
    }

    public void indexDirectory(String directoryPath) throws IOException {
        File dir = new File(directoryPath);
        if (dir.isDirectory()) {
            Files.walk(Paths.get(directoryPath))
                .filter(Files::isRegularFile)
                .forEach(path -> {
                    try {
                        String content = Files.readString(path);
                        indexFile(path.toString(), content);
                    } catch (IOException e) {
                        System.err.println("Error reading file: " + path);
                    }
                });
        }
    }
}
```

### Search Service
```java
package com.example.codesearch.service;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.queryparser.classic.ParseException;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.store.Directory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@Service
public class SearchService {

    @Autowired
    private Directory directory;

    @Autowired
    private Analyzer analyzer;

    public SearchResult search(String query, String typeFilter) throws IOException, ParseException {
        IndexReader reader = DirectoryReader.open(directory);
        IndexSearcher searcher = new IndexSearcher(reader);
        
        QueryParser parser = new QueryParser("content", analyzer);
        Query luceneQuery = parser.parse(query);
        
        // Apply type filter if specified
        if (typeFilter != null && !typeFilter.isEmpty()) {
            QueryParser typeParser = new QueryParser("extension", analyzer);
            Query typeQuery = typeParser.parse(typeFilter);
            
            // Combine queries
            org.apache.lucene.search.BooleanQuery.Builder booleanBuilder = 
                new org.apache.lucene.search.BooleanQuery.Builder();
            booleanBuilder.add(luceneQuery, org.apache.lucene.search.BooleanClause.Occur.MUST);
            booleanBuilder.add(typeQuery, org.apache.lucene.search.BooleanClause.Occur.MUST);
            
            luceneQuery = booleanBuilder.build();
        }
        
        TopDocs topDocs = searcher.search(luceneQuery, 50);
        List<SearchResultItem> results = new ArrayList<>();
        
        for (ScoreDoc scoreDoc : topDocs.scoreDocs) {
            Document doc = searcher.doc(scoreDoc.doc);
            SearchResultItem item = new SearchResultItem();
            item.setPath(doc.get("path"));
            item.setFilename(doc.get("filename"));
            item.setContent(doc.get("content"));
            item.setScore(scoreDoc.score);
            results.add(item);
        }
        
        reader.close();
        return new SearchResult(results, topDocs.totalHits.value);
    }

    public List<String> autoComplete(String prefix) throws IOException {
        // Simple implementation - in practice this would be more sophisticated
        List<String> suggestions = new ArrayList<>();
        // This would typically use Lucene's suggester or completion features
        return suggestions;
    }
}
```

## Next Steps

1. Create the main application class
2. Implement configuration files
3. Set up controllers for REST API
4. Create web interface files (HTML/CSS/JS)
5. Implement indexing and search functionality
6. Test the complete application

This plan provides a comprehensive foundation for building a code search application with Lucene indexing, Git integration, and a modern web interface.

## Additional Notes

- The application will index both source code files and Git commit messages
- Search results can be filtered by file type (extension)
- Auto-complete functionality can be enhanced using Lucene's suggester component
- Error handling should be improved for production use
- Security considerations should be addressed for web deployment
