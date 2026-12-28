package com.project.ChatProject.publisher;

import com.project.ChatProject.dto.event.MemberEvent;
import com.project.ChatProject.dto.event.ProfileImageChangedEvent;
import com.project.ChatProject.repository.ChatRoomMemberRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MemberEventPublisherTest {

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @Mock
    private ChatRoomMemberRepository chatRoomMemberRepository;

    @InjectMocks
    private MemberEventPublisher memberEventPublisher;

    @Test
    void publishHiddenEventSendsBlockerIdToBlockedMemberQueue() {
        MemberEvent event = MemberEvent.hidden(1L);

        memberEventPublisher.publishHiddenEvent(event, 2L);

        verify(messagingTemplate).convertAndSendToUser(
                "2",
                "/queue/member-visibility",
                event
        );
    }

    @Test
    void publishHiddenEventSendsUnblockedEventToPreviouslyBlockedMemberQueue() {
        // 추가: 차단과 같은 개인 queue로 차단 해제 이벤트를 전달한다.
        MemberEvent event = MemberEvent.unhidden(1L);

        memberEventPublisher.publishHiddenEvent(event, 2L);

        verify(messagingTemplate).convertAndSendToUser(
                "2",
                "/queue/member-visibility",
                event
        );
    }

    @Test
    void publishProfileImageChangedSendsToTheChangedMemberAndEligibleRoomMembers() {
        ProfileImageChangedEvent event = new ProfileImageChangedEvent(1L);
        when(chatRoomMemberRepository.findProfileImageChangeRecipientIds(1L))
                .thenReturn(List.of(2L, 3L));

        memberEventPublisher.publishProfileImageChanged(event);

        verify(messagingTemplate).convertAndSendToUser("1", "/queue/profile-image-changed", event);
        verify(messagingTemplate).convertAndSendToUser("2", "/queue/profile-image-changed", event);
        verify(messagingTemplate).convertAndSendToUser("3", "/queue/profile-image-changed", event);
        verifyNoMoreInteractions(messagingTemplate);
    }

    @Test
    void publishProfileImageChangedSendsToTheChangedMemberWithoutRoomRecipients() {
        ProfileImageChangedEvent event = new ProfileImageChangedEvent(1L);
        when(chatRoomMemberRepository.findProfileImageChangeRecipientIds(1L))
                .thenReturn(List.of());

        memberEventPublisher.publishProfileImageChanged(event);

        verify(messagingTemplate).convertAndSendToUser("1", "/queue/profile-image-changed", event);
        verifyNoMoreInteractions(messagingTemplate);
    }
}
