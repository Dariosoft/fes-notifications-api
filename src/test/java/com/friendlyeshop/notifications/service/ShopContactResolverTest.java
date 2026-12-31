package com.friendlyeshop.notifications.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.friendlyeshop.notifications.client.ShopSpec;
import com.friendlyeshop.notifications.model.enums.DeliveryChannel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class ShopContactResolverTest {

    private final ShopContactResolver resolver = new ShopContactResolver();

    @Test
    void resolvesWhatsappContactFromTheStorePhone() {
        ContactResolution resolution = resolver.resolve(
                spec("+573001234567", "seller@example.com", "whatsapp"));

        assertThat(resolution.available()).isTrue();
        assertThat(resolution.channel()).isEqualTo(DeliveryChannel.WHATSAPP);
        assertThat(resolution.recipient()).isEqualTo("+573001234567");
    }

    @Test
    void resolvesEmailContactFromTheStoreEmail() {
        ContactResolution resolution = resolver.resolve(
                spec(null, "seller@example.com", "email"));

        assertThat(resolution.available()).isTrue();
        assertThat(resolution.channel()).isEqualTo(DeliveryChannel.EMAIL);
        assertThat(resolution.recipient()).isEqualTo("seller@example.com");
    }

    @Test
    void normalizesTheContactMethodCaseAndOuterSpaces() {
        ContactResolution whatsapp = resolver.resolve(
                spec("+573001234567", null, "  WhatsApp "));
        ContactResolution email = resolver.resolve(
                spec(null, "seller@example.com", " EMAIL "));

        assertThat(whatsapp.available()).isTrue();
        assertThat(whatsapp.channel()).isEqualTo(DeliveryChannel.WHATSAPP);
        assertThat(email.available()).isTrue();
        assertThat(email.channel()).isEqualTo(DeliveryChannel.EMAIL);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
        "   ",
        "3001234567",
        "573001234567",
        "+0300123456",
        "+57 300 1234567",
        "+57300123456a",
        "+1234567890123456"
    })
    void reportsUnavailableWhatsappContactWhenThePhoneIsMissingOrInvalid(String phone) {
        ContactResolution resolution = resolver.resolve(spec(phone, "seller@example.com", "whatsapp"));

        assertThat(resolution.available()).isFalse();
        assertThat(resolution.channel()).isEqualTo(DeliveryChannel.WHATSAPP);
        assertThat(resolution.recipient()).isNull();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "not-an-email", "Ada <ada@example.com>", "a@b.com,c@d.com"})
    void reportsUnavailableEmailContactWhenTheEmailIsMissingOrInvalid(String email) {
        ContactResolution resolution = resolver.resolve(spec("+573001234567", email, "email"));

        assertThat(resolution.available()).isFalse();
        assertThat(resolution.channel()).isEqualTo(DeliveryChannel.EMAIL);
        assertThat(resolution.recipient()).isNull();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "sms", "WHATSAPP_SMS"})
    void reportsUnavailableUnknownChannelWhenContactMethodIsMissingOrInvalid(String method) {
        ContactResolution resolution = resolver.resolve(
                spec("+573001234567", "seller@example.com", method));

        assertThat(resolution.available()).isFalse();
        assertThat(resolution.channel()).isEqualTo(DeliveryChannel.UNKNOWN);
        assertThat(resolution.recipient()).isNull();
    }

    private static ShopSpec spec(String whatsappPhone, String contactEmail, String contactMethod) {
        return new ShopSpec("spec-1", "shop-1", whatsappPhone, contactEmail, contactMethod);
    }
}
