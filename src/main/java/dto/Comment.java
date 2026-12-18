package dto;

import java.time.LocalDateTime;
import java.util.UUID;

public class Comment {
    private final UUID id;
    private final String text;
    private final LocalDateTime createdAt;

    public Comment(String text) {
        this.id = UUID.randomUUID();
        this.text = text;
        this.createdAt = LocalDateTime.now();
    }

    public UUID getId() {
        return id;
    }

    public String getText() {
        return text;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
