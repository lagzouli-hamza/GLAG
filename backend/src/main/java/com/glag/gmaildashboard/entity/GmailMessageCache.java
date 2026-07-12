package com.glag.gmaildashboard.entity;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "gmail_message_cache", indexes = {
        @Index(name = "idx_cache_account_label", columnList = "account_id,label"),
        @Index(name = "idx_cache_message", columnList = "gmail_message_id")
})
public class GmailMessageCache {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private GmailAccount account;

    @Column(name = "gmail_message_id", nullable = false)
    private String gmailMessageId;

    @Column(name = "thread_id")
    private String threadId;

    @Column(nullable = false)
    private String label;

    private String sender;
    private String subject;

    @Column(length = 1024)
    private String snippet;

    @Column(name = "received_at")
    private Instant receivedAt;

    @Column(name = "is_read")
    private Boolean read;
}
