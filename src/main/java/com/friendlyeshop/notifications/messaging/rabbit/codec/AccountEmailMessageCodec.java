package com.friendlyeshop.notifications.messaging.rabbit.codec;

import com.friendlyeshop.notifications.exception.InvalidAccountEmailMessageException;
import com.friendlyeshop.notifications.messaging.rabbit.model.dto.AccountEmailMessage;
import com.friendlyeshop.notifications.messaging.rabbit.model.dto.AccountEmailVariables;
import com.friendlyeshop.notifications.model.enums.AccountEmailTemplate;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import java.net.URI;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
public class AccountEmailMessageCodec {

    private static final int MAX_MESSAGE_ID_LENGTH = 100;

    private final JsonMapper jsonMapper;

    public AccountEmailMessageCodec(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public AccountEmailMessage decode(String body) {
        JsonNode root = parse(body);
        return new AccountEmailMessage(
                requiredMessageId(root),
                requiredTemplate(root),
                requiredRecipient(root),
                requiredVariables(root));
    }

    private JsonNode parse(String body) {
        if (body == null || body.isBlank()) {
            throw new InvalidAccountEmailMessageException("Account email payload is empty");
        }
        try {
            JsonNode root = jsonMapper.readTree(body);
            if (root == null || !root.isObject()) {
                throw new InvalidAccountEmailMessageException(
                        "Account email payload is not a JSON object");
            }
            return root;
        } catch (InvalidAccountEmailMessageException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new InvalidAccountEmailMessageException("Malformed account email payload", exception);
        }
    }

    private String requiredMessageId(JsonNode root) {
        String messageId = requiredText(root, "messageId");
        if (messageId.length() > MAX_MESSAGE_ID_LENGTH) {
            throw new InvalidAccountEmailMessageException("Account email messageId is too long");
        }
        return messageId;
    }

    private AccountEmailTemplate requiredTemplate(JsonNode root) {
        String value = requiredText(root, "template");
        try {
            return AccountEmailTemplate.valueOf(value);
        } catch (IllegalArgumentException exception) {
            throw new InvalidAccountEmailMessageException("Account email template is not supported", exception);
        }
    }

    private String requiredRecipient(JsonNode root) {
        String recipient = requiredText(root, "to");
        if (!isValidEmailAddress(recipient)) {
            throw new InvalidAccountEmailMessageException("Account email recipient is invalid");
        }
        return recipient;
    }

    private AccountEmailVariables requiredVariables(JsonNode root) {
        JsonNode variables = root.get("variables");
        if (variables == null || variables.isNull() || !variables.isObject()) {
            throw new InvalidAccountEmailMessageException("Account email variables must be an object");
        }
        return new AccountEmailVariables(
                requiredActionUrl(variables),
                requiredExpiresInMinutes(variables),
                requiredText(variables, "recipientName"));
    }

    private String requiredActionUrl(JsonNode variables) {
        String value = requiredText(variables, "actionUrl");
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException exception) {
            throw new InvalidAccountEmailMessageException("Account email actionUrl is malformed", exception);
        }
        String scheme = uri.getScheme();
        boolean httpScheme = "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
        if (!uri.isAbsolute() || !httpScheme || uri.getHost() == null || uri.getHost().isBlank()) {
            throw new InvalidAccountEmailMessageException("Account email actionUrl is not a valid HTTP(S) URL");
        }
        return value;
    }

    private int requiredExpiresInMinutes(JsonNode variables) {
        JsonNode value = variables.get("expiresInMinutes");
        if (value == null || value.isNull() || !value.isIntegralNumber()
                || !value.canConvertToInt() || value.intValue() <= 0) {
            throw new InvalidAccountEmailMessageException(
                    "Account email expiresInMinutes must be a positive integer");
        }
        return value.intValue();
    }

    private String requiredText(JsonNode source, String field) {
        JsonNode value = source.get(field);
        if (value == null || value.isNull() || !value.isString() || value.asString().isBlank()) {
            throw new InvalidAccountEmailMessageException("Account email is missing " + field);
        }
        return value.asString();
    }

    private boolean isValidEmailAddress(String value) {
        try {
            InternetAddress address = new InternetAddress(value, true);
            address.validate();
            return address.getPersonal() == null && value.equals(address.getAddress());
        } catch (AddressException exception) {
            return false;
        }
    }
}
