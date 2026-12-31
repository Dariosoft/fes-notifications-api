package com.friendlyeshop.notifications.service;

import com.friendlyeshop.notifications.client.ShopSpec;
import com.friendlyeshop.notifications.model.enums.DeliveryChannel;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class ShopContactResolver {

    private static final Pattern E164_PHONE = Pattern.compile("\\+[1-9]\\d{1,14}");

    public ContactResolution resolve(ShopSpec spec) {
        String contactMethod = normalize(spec.contactMethod());
        return switch (contactMethod) {
            case "whatsapp" -> resolveWhatsapp(spec.whatsappPhone());
            case "email" -> resolveEmail(spec.contactEmail());
            default -> ContactResolution.unavailable(DeliveryChannel.UNKNOWN);
        };
    }

    private ContactResolution resolveWhatsapp(String whatsappPhone) {
        if (whatsappPhone == null || whatsappPhone.isBlank()) {
            return ContactResolution.unavailable(DeliveryChannel.WHATSAPP);
        }
        String phone = whatsappPhone.trim();
        if (!E164_PHONE.matcher(phone).matches()) {
            return ContactResolution.unavailable(DeliveryChannel.WHATSAPP);
        }
        return ContactResolution.resolved(DeliveryChannel.WHATSAPP, phone);
    }

    private ContactResolution resolveEmail(String contactEmail) {
        if (contactEmail == null || contactEmail.isBlank()) {
            return ContactResolution.unavailable(DeliveryChannel.EMAIL);
        }
        String email = contactEmail.trim();
        if (!isValidEmailAddress(email)) {
            return ContactResolution.unavailable(DeliveryChannel.EMAIL);
        }
        return ContactResolution.resolved(DeliveryChannel.EMAIL, email);
    }

    private String normalize(String contactMethod) {
        if (contactMethod == null) {
            return "";
        }
        return contactMethod.trim().toLowerCase(Locale.ROOT);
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
