package com.project.ChatProject.repository;

import com.project.ChatProject.dto.projection.ChatRoomUnreadCountProjection;
import com.project.ChatProject.dto.projection.DirectChatRoomDisplayNameProjection;
import com.project.ChatProject.entity.ChatRoomMember;
import com.project.ChatProject.entity.enums.ChatRoomType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ChatRoomMemberRepository extends JpaRepository<ChatRoomMember, Long> {

    // 현재 Member가 속해있는 모든 채팅방의 채팅방 멤버 조회
    @Query(
            value = """
                SELECT crm
                FROM ChatRoomMember crm
                JOIN FETCH crm.chatRoom cr
                WHERE crm.member.id = :memberId
                    AND crm.leftAt IS NULL
                    AND cr.deletedAt IS NULL
                    AND (
                        cr.type <>
                            com.project.ChatProject.entity.enums.ChatRoomType.DIRECT
                        OR NOT EXISTS (
                            SELECT mb.id
                            FROM MemberBlock mb, ChatRoomMember other
                            WHERE mb.blocked.id = :memberId
                                AND mb.blocker = other.member
                                AND other.chatRoom = cr
                                AND other.member.id <> :memberId
                        )
                    )
                ORDER BY COALESCE(cr.lastMessageAt, cr.createdAt) DESC
                """
    )
    List<ChatRoomMember> findAllActiveByMemberId(
            @Param("memberId") Long memberId
    );

    Optional<ChatRoomMember> findByChatRoomIdAndMemberId(
            Long roomId,
            Long memberId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
            value = """
                    SELECT crm
                    FROM ChatRoomMember crm
                    WHERE crm.chatRoom.id = :roomId
                        AND crm.member.id = :memberId
                    """
    )
    Optional<ChatRoomMember> findByChatRoomIdAndMemberIdForUpdate(
            @Param("roomId") Long roomId,
            @Param("memberId") Long memberId
    );


    // 해당 채팅방의 모든 참여자 id 조회 - 나를 차단한 유저제외
    @Query(
            value = """
                    SELECT crm
                    FROM ChatRoomMember crm
                    JOIN FETCH crm.member m
                    WHERE crm.chatRoom.id = :roomId
                        AND crm.leftAt IS NULL
                        AND NOT EXISTS(
                            SELECT mb.id
                            FROM MemberBlock mb
                            WHERE mb.blocked.id = :memberId
                                AND mb.blocker = m
                    )
                    """
    )
    List<ChatRoomMember> findAllParticipatingByChatRoomId(
            @Param("roomId") Long chatRoomId,
            @Param("memberId") Long memberId
    );

    // 채팅방별 읽지 않은 메세지 반환
    @Query(
            value = """
                    SELECT crm.chatRoom.id As roomId,
                           COUNT(cm.id) AS unreadCount
                    FROM ChatRoomMember crm
                    LEFT JOIN crm.lastReadMessage lastRead
                    JOIN ChatMessage cm
                        ON crm.chatRoom = cm.chatRoom
                    WHERE crm.member.id = :memberId
                        AND crm.leftAt IS NULL
                        AND crm.chatRoom.deletedAt IS NULL
                        AND cm.createdAt >= crm.joinedAt
                        AND (lastRead.id IS NULL
                             OR cm.createdAt > lastRead.createdAt
                             OR (
                                 cm.createdAt = lastRead.createdAt
                                 AND cm.id > lastRead.id
                             )
                        )
                        AND (cm.sender IS NULL OR cm.sender.id <> :memberId)
                        AND NOT EXISTS (
                            SELECT mb.id
                            FROM MemberBlock mb
                            WHERE mb.blocked.id = :memberId
                              AND (
                                  mb.blocker = cm.sender
                                  OR mb.blocker = cm.relatedMember
                              )
                        )
                    GROUP BY crm.chatRoom.id
                    """
    )
    List<ChatRoomUnreadCountProjection> findUnreadCountsByMemberId(
            @Param("memberId") Long memberId
    );

    // 내가 속해있는 direct 채팅방, 상대방 이름 반환
    @Query(
            value = """
                    SELECT  crm.chatRoom.id AS roomId,
                            m.nickname AS nickname,
                            m.status AS status
                    FROM ChatRoomMember crm
                    JOIN crm.member m
                    WHERE crm.member.id <> :memberId
                        AND crm.chatRoom.id IN :roomIds
                        AND crm.chatRoom.type = :type
                        AND NOT EXISTS(
                            SELECT mb.id
                            FROM MemberBlock mb
                            WHERE mb.blocked.id = :memberId
                                AND mb.blocker = m
                        )
                    """
    )
    List<DirectChatRoomDisplayNameProjection> findDirectChatRoomTargetMemberName(
            @Param("roomIds") List<Long> roomIds,
            @Param("memberId") Long memberId,
            @Param("type") ChatRoomType type
    );

    // 현재 direct 채팅방의 상대방 id 조회
    @Query(
            value = """
                    SELECT crm.member.id
                    FROM ChatRoomMember crm
                    WHERE crm.chatRoom.id = :roomId
                        AND crm.member.id <> :senderId
                    """
    )
    Optional<Long> findTargetMemberId(
            @Param("roomId") Long roomId,
            @Param("senderId") Long senderId
    );

    // 현재 채팅방에 있는 모든 회원 id 조회 - 차단유저는 제외
    @Query(
            value = """
                    SELECT crm.member.id
                    FROM ChatRoomMember crm
                    WHERE crm.chatRoom.id = :roomId
                        AND crm.leftAt IS NULL
                        AND NOT EXISTS(
                            SELECT mb.id
                            FROM MemberBlock mb
                            WHERE mb.blocker.id = :visibilityMemberId
                                AND mb.blocked = crm.member
                        )
                    """
    )
    List<Long> findVisibleRecipientIds(
            @Param("roomId") Long roomId,
            @Param("visibilityMemberId") Long visibilityMemberId
    );

    @Query("""
            SELECT DISTINCT recipient.member.id
            FROM ChatRoomMember recipient
            WHERE recipient.leftAt IS NULL
                AND recipient.chatRoom.deletedAt IS NULL
                AND recipient.member.id <> :memberId
                AND recipient.member.status = com.project.ChatProject.entity.enums.MemberStatus.ACTIVE
                AND EXISTS (
                    SELECT changedMember.id
                    FROM ChatRoomMember changedMember
                    WHERE changedMember.member.id = :memberId
                        AND changedMember.chatRoom = recipient.chatRoom
                        AND changedMember.leftAt IS NULL
                )
                AND NOT EXISTS (
                    SELECT mb.id
                    FROM MemberBlock mb
                    WHERE mb.blocker.id = :memberId
                        AND mb.blocked = recipient.member
                )
            """)
    List<Long> findProfileImageChangeRecipientIds(@Param("memberId") Long memberId);

    // 현재 채팅방에 있는 모든 회원 id 조회
    @Query(
            value = """
                    SELECT crm.member.id
                    FROM ChatRoomMember crm
                    WHERE crm.chatRoom.id = :roomId
                        AND crm.leftAt IS NULL
                    """
    )
    List<Long> findRecipientIds(@Param("roomId") Long roomId);
}
