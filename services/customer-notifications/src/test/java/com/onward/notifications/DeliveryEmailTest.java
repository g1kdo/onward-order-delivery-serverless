package com.onward.notifications;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DeliveryEmailTest {

    @Test
    void escapesCustomerTextInTheHtmlPart() {
        assertEquals("1 x &lt;b&gt;Tea&lt;/b&gt; &amp; &quot;cake&quot; &#39;x&#39;", DeliveryEmail.escape("1 x <b>Tea</b> & \"cake\" 'x'"));
        assertEquals("plain text", DeliveryEmail.escape("plain text"));
    }
}
