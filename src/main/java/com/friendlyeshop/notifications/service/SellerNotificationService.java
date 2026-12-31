package com.friendlyeshop.notifications.service;

import com.friendlyeshop.notifications.client.AccountShopSpecsClient;
import com.friendlyeshop.notifications.client.EmailSender;
import com.friendlyeshop.notifications.client.ShopSpec;
import com.friendlyeshop.notifications.client.WhatsAppCloudApiClient;
import com.friendlyeshop.notifications.config.NotificationProperties;
import com.friendlyeshop.notifications.exception.InvalidSellerNotificationException;
import com.friendlyeshop.notifications.exception.ShopSpecsNotFoundException;
import com.friendlyeshop.notifications.messaging.rabbit.codec.OrderPlacedMessageCodec;
import com.friendlyeshop.notifications.messaging.rabbit.model.dto.OrderPlacedMessage;
import com.friendlyeshop.notifications.model.enums.DeliveryChannel;
import com.friendlyeshop.notifications.repository.DeliveryRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SellerNotificationService {

    private static final String STATUS_SENT = "SENT";

    private static final String STATUS_FAILED = "FAILED";

    private final OrderPlacedMessageCodec codec;

    private final DeliveryRepository deliveryRepository;

    private final AccountShopSpecsClient accountShopSpecsClient;

    private final ShopContactResolver shopContactResolver;

    private final WhatsAppCloudApiClient whatsAppCloudApiClient;

    private final OrderPlacedEmailRenderer orderPlacedEmailRenderer;

    private final EmailSender emailSender;

    private final NotificationProperties notificationProperties;

    public SellerNotificationService(
            OrderPlacedMessageCodec codec,
            DeliveryRepository deliveryRepository,
            AccountShopSpecsClient accountShopSpecsClient,
            ShopContactResolver shopContactResolver,
            WhatsAppCloudApiClient whatsAppCloudApiClient,
            OrderPlacedEmailRenderer orderPlacedEmailRenderer,
            EmailSender emailSender,
            NotificationProperties notificationProperties) {
        this.codec = codec;
        this.deliveryRepository = deliveryRepository;
        this.accountShopSpecsClient = accountShopSpecsClient;
        this.shopContactResolver = shopContactResolver;
        this.whatsAppCloudApiClient = whatsAppCloudApiClient;
        this.orderPlacedEmailRenderer = orderPlacedEmailRenderer;
        this.emailSender = emailSender;
        this.notificationProperties = notificationProperties;
    }

    @Transactional
    public NotificationOutcome process(String messageIdHeader, String body) {
        Optional<OrderPlacedMessage> decoded = codec.decode(body);
        if (decoded.isEmpty()) {
            return NotificationOutcome.IGNORED;
        }
        OrderPlacedMessage message = decoded.get();
        String messageId = resolveMessageId(messageIdHeader, message.eventId());
        if (deliveryRepository.existsByMessageId(messageId)) {
            return NotificationOutcome.DUPLICATE;
        }
        return deliverOrderPlaced(messageId, message);
    }

    private NotificationOutcome deliverOrderPlaced(
            String messageId, OrderPlacedMessage message) {
        ShopSpec shopSpec;
        try {
            shopSpec = accountShopSpecsClient.findByAccountId(message.tenantId());
        } catch (ShopSpecsNotFoundException exception) {
            return recordUnavailableContact(messageId, message, DeliveryChannel.UNKNOWN);
        }
        ContactResolution contact = shopContactResolver.resolve(shopSpec);
        if (!contact.available()) {
            return recordUnavailableContact(messageId, message, contact.channel());
        }
        int inserted = deliveryRepository.insertIfAbsent(
                messageId,
                message.orderId(),
                message.tenantId(),
                contact.channel().name(),
                STATUS_SENT);
        if (inserted == 0) {
            return NotificationOutcome.DUPLICATE;
        }
        deliver(contact.channel(), contact.recipient(), message);
        return NotificationOutcome.DELIVERED;
    }

    private NotificationOutcome recordUnavailableContact(
            String messageId, OrderPlacedMessage message, DeliveryChannel channel) {
        int inserted = deliveryRepository.insertIfAbsent(
                messageId,
                message.orderId(),
                message.tenantId(),
                channel.name(),
                STATUS_FAILED);
        return inserted == 0 ? NotificationOutcome.DUPLICATE : NotificationOutcome.CONTACT_UNAVAILABLE;
    }

    private String resolveMessageId(String messageIdHeader, String eventId) {
        if (messageIdHeader != null && !messageIdHeader.isBlank()) {
            return messageIdHeader;
        }
        if (eventId != null && !eventId.isBlank()) {
            return eventId;
        }
        throw new InvalidSellerNotificationException(
                "Seller notification has no stable message identifier");
    }

    private void deliver(DeliveryChannel channel, String recipient, OrderPlacedMessage message) {
        String orderUrl = orderUrl(message.orderId());
        switch (channel) {
            case WHATSAPP -> whatsAppCloudApiClient.sendTemplate(
                    recipient,
                    notificationProperties.getWhatsapp().getTemplateName(),
                    notificationProperties.getWhatsapp().getTemplateLanguage(),
                    message.orderNumber(),
                    orderUrl);
            case EMAIL -> emailSender.send(
                    orderPlacedEmailRenderer.render(recipient, message.orderNumber(), orderUrl));
            default -> throw new IllegalStateException(
                    "Cannot deliver notification without a supported contact channel");
        }
    }

    private String orderUrl(UUID orderId) {
        String baseUrl = notificationProperties.getPublicStoreBaseUrl();
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        return baseUrl + "/pedidos/" + orderId;
    }
}
