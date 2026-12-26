/****************************************************************
 * Licensed to the Apache Software Foundation (ASF) under one   *
 * or more contributor license agreements.  See the NOTICE file *
 * distributed with this work for additional information        *
 * regarding copyright ownership.  The ASF licenses this file   *
 * to you under the Apache License, Version 2.0 (the            *
 * "License"); you may not use this file except in compliance   *
 * with the License.  You may obtain a copy of the License at   *
 *                                                              *
 *   http://www.apache.org/licenses/LICENSE-2.0                 *
 *                                                              *
 * Unless required by applicable law or agreed to in writing,   *
 * software distributed under the License is distributed on an  *
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY       *
 * KIND, either express or implied.  See the License for the    *
 * specific language governing permissions and limitations      *
 * under the License.                                           *
 ****************************************************************/


package org.apache.jsieve;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import org.apache.jsieve.mail.ActionRedirect;
import org.apache.jsieve.parser.address.SieveAddress;
import org.apache.jsieve.parser.generated.ParseException;
import org.apache.jsieve.utils.JUnitUtils;
import org.apache.jsieve.utils.SieveMailAdapter;
import org.junit.Test;

/**
 * A redirect names one address (RFC 5228 sections 2.4.2.3 and 4.2).
 */
public class RedirectAddressTest {

    @Test
    public void aRedirectToSomethingThatIsNotAnAddressShouldBeRejected() {
        assertRejected("u0");
        assertRejected("<@relay.example:alice@example.org>");
    }

    @Test
    public void groupsAndListsShouldBeRejected() {
        assertRejected("friends: alice@example.org;");
        assertRejected("friends: alice@example.org, bob@example.org;");
        assertRejected("alice@example.org, bob@example.org");
        assertRejected("alice@example.org,");
        assertRejected(",alice@example.org");
        assertRejected("");
        assertRejected("<>");
    }

    @Test
    public void malformedAddressesShouldBeRejected() {
        assertRejected("alice@");
        assertRejected("@example.org");
        assertRejected("alice..bob@example.org");
        assertRejected("alice.@example.org");
        assertRejected("alice@example..org");
        assertRejected("alice@example.org.");
        assertRejected("alice@example.org\r\nBcc: bob@example.org");
        assertRejected("\"ali\u0000ce\"@example.org");
        assertRejected("alice@[1.2.3.4\u0007]");
        assertRejected("ali\u0085ce@example.org");
        assertRejected("\"a\u2028b\"@example.org");
        assertRejected("alice@exa\u2029mple.org");
        assertRejected("alice@[]");
        assertRejected("alice@[ 1.2.3.4 ]");
    }

    @Test
    public void unpairedSurrogatesShouldBeRejected() {
        // A script read as UTF-8 cannot hold one: the address parser checks it nonetheless
        assertThatThrownBy(() -> SieveAddress.parse("\uD800@example.org"))
            .isInstanceOf(org.apache.jsieve.parser.generated.address.ParseException.class);
        assertThatThrownBy(() -> SieveAddress.parse("alice@exa\uDC00mple.org"))
            .isInstanceOf(org.apache.jsieve.parser.generated.address.ParseException.class);
    }

    @Test
    public void validAddressesShouldBeAccepted() throws Exception {
        for (String address : new String[] {
                "alice@example.org",
                "<alice@example.org>",
                "Alice <alice@example.org>",
                "\"Alice Liddell\" <alice@example.org>",
                "\"alice\"@example.org",
                "\"alice liddell\"@example.org",
                "\"\"@example.org",
                "alice.liddell@example.org",
                "alice@[192.0.2.1]",
                "alice@[IPv6:2001:db8::1]",
                "\ud83d\ude00@example.org",
                "alice (the one) @example.org",
                "dédé@éxample.org"}) {
            SieveMailAdapter mail = (SieveMailAdapter) JUnitUtils.createMail();

            new ConfigurationManager().build().interpret(mail, script(redirect(address)));

            assertThat(mail.getActions()).as(address).singleElement().isInstanceOf(ActionRedirect.class);
        }
    }

    @Test
    public void addressesWithManyDotsShouldBeAccepted() throws Exception {
        String dotted = "a" + ".a".repeat(100_000);
        for (String address : new String[] {
                dotted + "@example.org",
                "alice@" + dotted,
                "\"" + dotted + "\"@example.org"}) {
            SieveMailAdapter mail = (SieveMailAdapter) JUnitUtils.createMail();

            new ConfigurationManager().build().interpret(mail, script(redirect(address)));

            assertThat(mail.getActions()).singleElement().isInstanceOf(ActionRedirect.class);
        }
    }

    @Test
    public void malformedAddressesWithManyDotsShouldBeRejected() {
        String dotted = "a" + ".a".repeat(100_000);
        for (String malformed : new String[] {dotted + ".", "." + dotted, dotted + ".." + dotted}) {
            assertRejected(malformed + "@example.org");
            assertRejected("alice@" + malformed);
        }
    }

    @Test
    public void onlyALocalPartThatIsNotADotAtomShouldBeQuoted() throws Exception {
        assertThat(SieveAddress.parse("\"alice.liddell\"@example.org").getAddrSpec())
            .isEqualTo("alice.liddell@example.org");
        assertThat(SieveAddress.parse("\"d\u00e9d\u00e9.\ud83d\ude00\"@example.org").getAddrSpec())
            .isEqualTo("d\u00e9d\u00e9.\ud83d\ude00@example.org");
        for (String quoted : new String[] {
                "\"\"@example.org",
                "\".alice\"@example.org",
                "\"alice.\"@example.org",
                "\"alice..liddell\"@example.org",
                "\"alice liddell\"@example.org",
                "\"alice@home\"@example.org"}) {
            assertThat(SieveAddress.parse(quoted).getAddrSpec()).isEqualTo(quoted);
        }
    }

    private static void assertRejected(String address) {
        assertThatThrownBy(() -> new ConfigurationManager().build().parse(script(redirect(address))))
            .as(address)
            .isInstanceOf(ParseException.class);
    }

    private static String redirect(String address) {
        return "redirect \"" + address.replace("\\", "\\\\").replace("\"", "\\\"") + "\";";
    }

    private static ByteArrayInputStream script(String script) {
        return new ByteArrayInputStream(script.getBytes(StandardCharsets.UTF_8));
    }
}
