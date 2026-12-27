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