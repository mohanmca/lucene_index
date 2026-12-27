package com.example.codesearch.service;

import java.util.List;

public record EmailMessage(
        String id,
        String folder,
        String modified,
        String subject,
        String sender,
        String senderAddress,
        String recipients,
        String received,
        List<String> attachments,
        String body) {
}
