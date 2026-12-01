package com.project.ChatProject.dto.response;

import com.project.ChatProject.entity.ChatRoom;
import com.project.ChatProject.entity.ChatRoomMember;
import com.project.ChatProject.entity.enums.ChatRoomMemberRole;
import com.project.ChatProject.entity.enums.ChatRoomType;

import java.time.Instant;

public record ChatRoomsResponse(
        Long roomId,
        ChatRoomType type,
        String name,
        ChatRoomMemberRole role,
        Instant lastMessageAt,
        Boolean muted,
        long unreadCount
) {
    public static ChatRoomsResponse of(
            ChatRoomMember chatRoomMember,
            long unreadCount
    ) {
        ChatRoom chatRoom = chatRoomMember.getChatRoom();

        return new ChatRoomsResponse(
                chatRoom.getId(),
                chatRoom.getType(),
                chatRoom.getName(),
                chatRoomMember.getRole(),
                chatRoom.getLastMessageAt(),
                chatRoomMember.getMuted(),
                unreadCount
        );

    }

    public static ChatRoomsResponse ofDirect(
            ChatRoomMember chatRoomMember,
            long unreadCount,
            String displayName
    ) {
        ChatRoom chatRoom = chatRoomMember.getChatRoom();

        return new ChatRoomsResponse(
                chatRoom.getId(),
                chatRoom.getType(),
                displayName,
                chatRoomMember.getRole(),
                chatRoom.getLastMessageAt(),
                chatRoomMember.getMuted(),
                unreadCount
        );

    }
}
