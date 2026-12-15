package kg.inai.hackathon.dto;

public record ChatConversationDto(
        Long id,
        String title,
        String subtitle,
        String statusLabel,
        String statusCss,
        String lastMessagePreview,
        String lastTime,
        long messageCount
) {}
