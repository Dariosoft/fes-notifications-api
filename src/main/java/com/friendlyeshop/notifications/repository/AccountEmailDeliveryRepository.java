package com.friendlyeshop.notifications.repository;

import com.friendlyeshop.notifications.model.AccountEmailDelivery;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountEmailDeliveryRepository extends JpaRepository<AccountEmailDelivery, String> {

    @Modifying
    @Query(value = "INSERT INTO account_email_deliveries "
            + "(message_id, template, recipient, status) "
            + "VALUES (:messageId, :template, :recipient, :status) "
            + "ON CONFLICT (message_id) DO NOTHING", nativeQuery = true)
    int insertIfAbsent(
            @Param("messageId") String messageId,
            @Param("template") String template,
            @Param("recipient") String recipient,
            @Param("status") String status);
}
