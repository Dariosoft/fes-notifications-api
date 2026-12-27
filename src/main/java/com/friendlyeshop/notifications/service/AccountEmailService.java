package com.friendlyeshop.notifications.service;

import com.friendlyeshop.notifications.client.EmailSender;
import com.friendlyeshop.notifications.messaging.rabbit.codec.AccountEmailMessageCodec;
import com.friendlyeshop.notifications.messaging.rabbit.model.dto.AccountEmailMessage;
import com.friendlyeshop.notifications.repository.AccountEmailDeliveryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountEmailService {

    private static final String STATUS = "SENT";

    private final AccountEmailMessageCodec codec;

    private final AccountEmailTemplateRenderer renderer;

    private final AccountEmailDeliveryRepository deliveryRepository;

    private final EmailSender emailSender;

    public AccountEmailService(
            AccountEmailMessageCodec codec,
            AccountEmailTemplateRenderer renderer,
            AccountEmailDeliveryRepository deliveryRepository,
            EmailSender emailSender) {
        this.codec = codec;
        this.renderer = renderer;
        this.deliveryRepository = deliveryRepository;
        this.emailSender = emailSender;
    }

    @Transactional
    public void process(String body) {
        AccountEmailMessage message = codec.decode(body);
        int inserted = deliveryRepository.insertIfAbsent(
                message.messageId(),
                message.template().name(),
                message.to(),
                STATUS);
        if (inserted == 0) {
            return;
        }
        emailSender.send(renderer.render(message));
    }
}
