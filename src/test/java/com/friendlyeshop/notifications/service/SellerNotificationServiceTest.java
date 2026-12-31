package com.friendlyeshop.notifications.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.friendlyeshop.notifications.client.AccountShopSpecsClient;
import com.friendlyeshop.notifications.client.EmailMessage;
import com.friendlyeshop.notifications.client.EmailSender;
import com.friendlyeshop.notifications.client.ShopSpec;
import com.friendlyeshop.notifications.client.WhatsAppCloudApiClient;
import com.friendlyeshop.notifications.config.NotificationProperties;
import com.friendlyeshop.notifications.exception.InvalidSellerNotificationException;
import com.friendlyeshop.notifications.exception.ShopSpecsNotFoundException;
import com.friendlyeshop.notifications.messaging.rabbit.codec.OrderPlacedMessageCodec;
import com.friendlyeshop.notifications.repository.DeliveryRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class SellerNotificationServiceTest {

    private static final UUID EVENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private static final UUID ORDER_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private static final UUID TENANT_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    private static final String MESSAGE_ID = "amqp-message-id";

    private static final String ORDER_NUMBER = "#123456";

    private static final String ORDER_URL = "https://shop.example.com/pedidos/" + ORDER_ID;

    private static final String BODY = "{"
            + "\"eventId\":\"" + EVENT_ID + "\","
            + "\"eventType\":\"order.placed\","
            + "\"occurredAt\":\"2026-12-31T12:00:00Z\","
            + "\"orderId\":\"" + ORDER_ID + "\","
            + "\"tenantId\":\"" + TENANT_ID + "\","
            + "\"items\":[],"
            + "\"totalsByCurrency\":[{\"currency\":\"COP\",\"total\":100}],"
            + "\"orderNumber\":\"123456\"}";

    @Mock
    private DeliveryRepository deliveryRepository;

    @Mock
    private AccountShopSpecsClient accountShopSpecsClient;

    @Mock
    private WhatsAppCloudApiClient whatsAppCloudApiClient;

    @Mock
    private EmailSender emailSender;

    private SellerNotificationService service;

    @BeforeEach
    void setUp() {
        NotificationProperties properties = new NotificationProperties();
        properties.getWhatsapp().setTemplateName("order_placed");
        properties.getWhatsapp().setTemplateLanguage("es");
        properties.setPublicStoreBaseUrl("https://shop.example.com/");
        service = new SellerNotificationService(
                new OrderPlacedMessageCodec(JsonMapper.builder().build()),
                deliveryRepository,
                accountShopSpecsClient,
                new ShopContactResolver(),
                whatsAppCloudApiClient,
                new OrderPlacedEmailRenderer(),
                emailSender,
                properties);
    }

    @Test
    void ignoresEventsOtherThanOrderPlaced() {
        String otherEvent = "{\"eventType\":\"order.cancelled\",\"eventId\":\"" + EVENT_ID + "\"}";

        NotificationOutcome outcome = service.process(MESSAGE_ID, otherEvent);

        assertThat(outcome).isEqualTo(NotificationOutcome.IGNORED);
        verifyNoInteractions(deliveryRepository, accountShopSpecsClient,
                whatsAppCloudApiClient, emailSender);
    }

    @Test
    void skipsAnAlreadyRegisteredMessageId() {
        when(deliveryRepository.existsByMessageId(MESSAGE_ID)).thenReturn(true);

        NotificationOutcome outcome = service.process(MESSAGE_ID, BODY);

        assertThat(outcome).isEqualTo(NotificationOutcome.DUPLICATE);
        verify(deliveryRepository, never()).insertIfAbsent(
                any(), any(), any(), any(), any());
        verifyNoInteractions(accountShopSpecsClient, whatsAppCloudApiClient, emailSender);
    }

    @Test
    void deliversWhatsappAndRegistersTheWhatsappSentDelivery() {
        when(deliveryRepository.existsByMessageId(MESSAGE_ID)).thenReturn(false);
        when(accountShopSpecsClient.findByAccountId(TENANT_ID)).thenReturn(
                new ShopSpec("spec-1", "shop-1", "+573001234567", "seller@example.com", "whatsapp"));
        when(deliveryRepository.insertIfAbsent(
                MESSAGE_ID, ORDER_ID, TENANT_ID, "WHATSAPP", "SENT")).thenReturn(1);

        NotificationOutcome outcome = service.process(MESSAGE_ID, BODY);

        assertThat(outcome).isEqualTo(NotificationOutcome.DELIVERED);
        verify(deliveryRepository).insertIfAbsent(
                MESSAGE_ID, ORDER_ID, TENANT_ID, "WHATSAPP", "SENT");
        verify(whatsAppCloudApiClient).sendTemplate(
                "+573001234567", "order_placed", "es", ORDER_NUMBER, ORDER_URL);
        verifyNoInteractions(emailSender);
    }

    @Test
    void deliversEmailAndRegistersTheEmailSentDelivery() {
        when(deliveryRepository.existsByMessageId(MESSAGE_ID)).thenReturn(false);
        when(accountShopSpecsClient.findByAccountId(TENANT_ID)).thenReturn(
                new ShopSpec("spec-1", "shop-1", null, "seller@example.com", "email"));
        when(deliveryRepository.insertIfAbsent(
                MESSAGE_ID, ORDER_ID, TENANT_ID, "EMAIL", "SENT")).thenReturn(1);

        NotificationOutcome outcome = service.process(MESSAGE_ID, BODY);

        assertThat(outcome).isEqualTo(NotificationOutcome.DELIVERED);
        verify(deliveryRepository).insertIfAbsent(
                MESSAGE_ID, ORDER_ID, TENANT_ID, "EMAIL", "SENT");
        ArgumentCaptor<EmailMessage> emailCaptor = ArgumentCaptor.forClass(EmailMessage.class);
        verify(emailSender).send(emailCaptor.capture());
        EmailMessage email = emailCaptor.getValue();
        assertThat(email.to()).isEqualTo("seller@example.com");
        assertThat(email.subject()).isEqualTo("Nuevo pedido #123456");
        assertThat(email.body()).contains(ORDER_NUMBER).contains(ORDER_URL);
        verifyNoInteractions(whatsAppCloudApiClient);
    }

    @Test
    void fallsBackToEventIdWhenTheHeaderIsMissingOrBlank() {
        when(deliveryRepository.existsByMessageId(EVENT_ID.toString())).thenReturn(true);

        assertThat(service.process(null, BODY)).isEqualTo(NotificationOutcome.DUPLICATE);
        assertThat(service.process("   ", BODY)).isEqualTo(NotificationOutcome.DUPLICATE);

        verify(deliveryRepository, org.mockito.Mockito.times(2))
                .existsByMessageId(EVENT_ID.toString());
    }

    @Test
    void returnsDuplicateWhenTheSentInsertLosesAConcurrentRace() {
        when(deliveryRepository.existsByMessageId(MESSAGE_ID)).thenReturn(false);
        when(accountShopSpecsClient.findByAccountId(TENANT_ID)).thenReturn(
                new ShopSpec("spec-1", "shop-1", "+573001234567", null, "whatsapp"));
        when(deliveryRepository.insertIfAbsent(
                MESSAGE_ID, ORDER_ID, TENANT_ID, "WHATSAPP", "SENT")).thenReturn(0);

        NotificationOutcome outcome = service.process(MESSAGE_ID, BODY);

        assertThat(outcome).isEqualTo(NotificationOutcome.DUPLICATE);
        verifyNoInteractions(whatsAppCloudApiClient, emailSender);
    }

    @Test
    void rejectsMessagesWithoutAStableIdentifier() {
        String bodyWithoutEventId = "{"
                + "\"eventType\":\"order.placed\","
                + "\"orderId\":\"" + ORDER_ID + "\","
                + "\"tenantId\":\"" + TENANT_ID + "\","
                + "\"orderNumber\":\"123456\"}";

        assertThatThrownBy(() -> service.process(null, bodyWithoutEventId))
                .isInstanceOf(InvalidSellerNotificationException.class)
                .hasMessageContaining("stable message identifier");
        verifyNoInteractions(deliveryRepository, accountShopSpecsClient,
                whatsAppCloudApiClient, emailSender);
    }

    @Test
    void recordsFailedDeliveryAndReturnsContactUnavailableWhenShopSpecsAreNotFound() {
        when(deliveryRepository.existsByMessageId(MESSAGE_ID)).thenReturn(false);
        when(accountShopSpecsClient.findByAccountId(TENANT_ID))
                .thenThrow(new ShopSpecsNotFoundException("not found"));
        when(deliveryRepository.insertIfAbsent(
                MESSAGE_ID, ORDER_ID, TENANT_ID, "UNKNOWN", "FAILED")).thenReturn(1);

        NotificationOutcome outcome = service.process(MESSAGE_ID, BODY);

        assertThat(outcome).isEqualTo(NotificationOutcome.CONTACT_UNAVAILABLE);
        verify(deliveryRepository).insertIfAbsent(
                MESSAGE_ID, ORDER_ID, TENANT_ID, "UNKNOWN", "FAILED");
        verifyNoInteractions(whatsAppCloudApiClient, emailSender);
    }

    @Test
    void recordsFailedDeliveryAndReturnsContactUnavailableWhenWhatsappPhoneIsInvalid() {
        when(deliveryRepository.existsByMessageId(MESSAGE_ID)).thenReturn(false);
        when(accountShopSpecsClient.findByAccountId(TENANT_ID)).thenReturn(
                new ShopSpec("spec-1", "shop-1", "not-a-phone", null, "whatsapp"));
        when(deliveryRepository.insertIfAbsent(
                MESSAGE_ID, ORDER_ID, TENANT_ID, "WHATSAPP", "FAILED")).thenReturn(1);

        NotificationOutcome outcome = service.process(MESSAGE_ID, BODY);

        assertThat(outcome).isEqualTo(NotificationOutcome.CONTACT_UNAVAILABLE);
        verify(deliveryRepository).insertIfAbsent(
                MESSAGE_ID, ORDER_ID, TENANT_ID, "WHATSAPP", "FAILED");
        verifyNoInteractions(whatsAppCloudApiClient, emailSender);
    }

    @Test
    void recordsFailedDeliveryAndReturnsContactUnavailableWhenEmailIsInvalid() {
        when(deliveryRepository.existsByMessageId(MESSAGE_ID)).thenReturn(false);
        when(accountShopSpecsClient.findByAccountId(TENANT_ID)).thenReturn(
                new ShopSpec("spec-1", "shop-1", null, "not-an-email", "email"));
        when(deliveryRepository.insertIfAbsent(
                MESSAGE_ID, ORDER_ID, TENANT_ID, "EMAIL", "FAILED")).thenReturn(1);

        NotificationOutcome outcome = service.process(MESSAGE_ID, BODY);

        assertThat(outcome).isEqualTo(NotificationOutcome.CONTACT_UNAVAILABLE);
        verify(deliveryRepository).insertIfAbsent(
                MESSAGE_ID, ORDER_ID, TENANT_ID, "EMAIL", "FAILED");
        verifyNoInteractions(whatsAppCloudApiClient, emailSender);
    }

    @Test
    void recordsFailedDeliveryAndReturnsContactUnavailableWhenContactMethodIsUnknown() {
        when(deliveryRepository.existsByMessageId(MESSAGE_ID)).thenReturn(false);
        when(accountShopSpecsClient.findByAccountId(TENANT_ID)).thenReturn(
                new ShopSpec("spec-1", "shop-1", "+573001234567", "seller@example.com", "sms"));
        when(deliveryRepository.insertIfAbsent(
                MESSAGE_ID, ORDER_ID, TENANT_ID, "UNKNOWN", "FAILED")).thenReturn(1);

        NotificationOutcome outcome = service.process(MESSAGE_ID, BODY);

        assertThat(outcome).isEqualTo(NotificationOutcome.CONTACT_UNAVAILABLE);
        verify(deliveryRepository).insertIfAbsent(
                MESSAGE_ID, ORDER_ID, TENANT_ID, "UNKNOWN", "FAILED");
        verifyNoInteractions(whatsAppCloudApiClient, emailSender);
    }

    @Test
    void returnsDuplicateWhenFailedDeliveryInsertLosesAConcurrentRace() {
        when(deliveryRepository.existsByMessageId(MESSAGE_ID)).thenReturn(false);
        when(accountShopSpecsClient.findByAccountId(TENANT_ID)).thenReturn(
                new ShopSpec("spec-1", "shop-1", null, null, "whatsapp"));
        when(deliveryRepository.insertIfAbsent(
                MESSAGE_ID, ORDER_ID, TENANT_ID, "WHATSAPP", "FAILED")).thenReturn(0);

        NotificationOutcome outcome = service.process(MESSAGE_ID, BODY);

        assertThat(outcome).isEqualTo(NotificationOutcome.DUPLICATE);
        verifyNoInteractions(whatsAppCloudApiClient, emailSender);
    }

    @Test
    void propagatesTransientShopSpecsFailureWithoutSending() {
        when(deliveryRepository.existsByMessageId(MESSAGE_ID)).thenReturn(false);
        when(accountShopSpecsClient.findByAccountId(TENANT_ID))
                .thenThrow(new IllegalStateException("account api unavailable"));

        assertThatThrownBy(() -> service.process(MESSAGE_ID, BODY))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("account api unavailable");
        verify(deliveryRepository, never()).insertIfAbsent(any(), any(), any(), any(), any());
        verifyNoInteractions(whatsAppCloudApiClient, emailSender);
    }

    @Test
    void propagatesWhatsappFailureSoTheTransactionRollsBackTheSentDelivery() {
        when(deliveryRepository.existsByMessageId(MESSAGE_ID)).thenReturn(false);
        when(accountShopSpecsClient.findByAccountId(TENANT_ID)).thenReturn(
                new ShopSpec("spec-1", "shop-1", "+573001234567", null, "whatsapp"));
        when(deliveryRepository.insertIfAbsent(
                MESSAGE_ID, ORDER_ID, TENANT_ID, "WHATSAPP", "SENT")).thenReturn(1);
        doThrow(new IllegalStateException("whatsapp unavailable")).when(whatsAppCloudApiClient)
                .sendTemplate(eq("+573001234567"), eq("order_placed"), eq("es"),
                        eq(ORDER_NUMBER), eq(ORDER_URL));

        assertThatThrownBy(() -> service.process(MESSAGE_ID, BODY))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("whatsapp unavailable");
        verifyNoInteractions(emailSender);
    }

    @Test
    void propagatesSmtpFailureSoTheTransactionRollsBackTheSentDelivery() {
        when(deliveryRepository.existsByMessageId(MESSAGE_ID)).thenReturn(false);
        when(accountShopSpecsClient.findByAccountId(TENANT_ID)).thenReturn(
                new ShopSpec("spec-1", "shop-1", null, "seller@example.com", "email"));
        when(deliveryRepository.insertIfAbsent(
                MESSAGE_ID, ORDER_ID, TENANT_ID, "EMAIL", "SENT")).thenReturn(1);
        doThrow(new IllegalStateException("smtp unavailable")).when(emailSender)
                .send(any(EmailMessage.class));

        assertThatThrownBy(() -> service.process(MESSAGE_ID, BODY))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("smtp unavailable");
        verifyNoInteractions(whatsAppCloudApiClient);
    }

    @Test
    void rejectsMalformedPayloadsAndMissingOrderFieldsWithoutSideEffects() {
        assertThatThrownBy(() -> service.process(MESSAGE_ID, "{not-json"))
                .isInstanceOf(InvalidSellerNotificationException.class);
        assertThatThrownBy(() -> service.process(MESSAGE_ID,
                "{\"eventType\":\"order.placed\",\"tenantId\":\"" + TENANT_ID + "\","
                        + "\"orderNumber\":\"123456\"}"))
                .isInstanceOf(InvalidSellerNotificationException.class);
        verifyNoInteractions(deliveryRepository, accountShopSpecsClient,
                whatsAppCloudApiClient, emailSender);
    }
}
