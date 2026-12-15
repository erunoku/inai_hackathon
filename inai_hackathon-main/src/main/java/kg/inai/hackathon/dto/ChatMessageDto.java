package kg.inai.hackathon.dto;

public record ChatMessageDto(
        Long id,
        Long authorId,
        String authorName,
        String authorInitials,
        String roleBadge,
        String roleCss,
        String body,
        String formattedTime,
        boolean mine,
        boolean canDelete
) {}
