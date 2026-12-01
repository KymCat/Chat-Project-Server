package com.project.ChatProject.dto.response;

import com.project.ChatProject.entity.ChatRoom;
import com.project.ChatProject.entity.enums.ChatRoomType;

import java.time.Instant;

public record ChatRoomResponse(
        Long roomId,
        ChatRoomType type,
        String name,
        Instant lastMessageAt,
        int memberCount
) {

    public static ChatRoomResponse create(
            ChatRoom chatRoom,
            int memberCount
    ) {
        return new ChatRoomResponse(
                chatRoom.getId(),
                chatRoom.getType(),
                chatRoom.getName(),
                chatRoom.getLastMessageAt(),
                memberCount
        );
    }
}
