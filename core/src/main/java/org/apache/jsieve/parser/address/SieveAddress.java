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


package org.apache.jsieve.parser.address;

import java.io.StringReader;
import java.util.regex.Pattern;

import org.apache.jsieve.parser.generated.address.ASTaddr_spec;
import org.apache.jsieve.parser.generated.address.ASTaddress;
import org.apache.jsieve.parser.generated.address.ASTaddress_list;
import org.apache.jsieve.parser.generated.address.ASTangle_addr;
import org.apache.jsieve.parser.generated.address.ASTdomain;
import org.apache.jsieve.parser.generated.address.ASTlocal_part;
import org.apache.jsieve.parser.generated.address.ASTphrase;
import org.apache.jsieve.parser.generated.address.AddressListParser;
import org.apache.jsieve.parser.generated.address.AddressListParserConstants;
import org.apache.jsieve.parser.generated.address.Node;
import org.apache.jsieve.parser.generated.address.ParseException;
import org.apache.jsieve.parser.generated.address.Token;

/**
 * An address as a script writes it (RFC 5228 section 2.4.2.3):
 * <code>sieve-address = addr-spec / phrase "&lt;" addr-spec "&gt;"</code>.
 * Routes, groups and lists are not permitted.
 */
public final class SieveAddress {

    /** RFC 5321 section 4.1.3: "[" 1*dcontent "]" */
    private static final Pattern ADDRESS_LITERAL = Pattern.compile("\\[[\\x21-\\x5A\\x5E-\\x7E]+\\]");

    /** RFC 5322 atext, with UTF8-non-ascii (RFC 6532 section 3.2), and the dot */
    private static final Pattern ATEXT_OR_DOT = Pattern.compile(
            "[\\p{Alnum}!#$%&'*+\\-/=?^_`{|}~\\x{80}-\\x{10FFFF}.]+");

    /**
     * Parses an address.
     *
     * @param value not null
     * @return the address, not null
     * @throws ParseException when the value is not exactly one sieve-address
     */
    public static SieveAddress parse(String value) throws ParseException {
        final ASTaddress_list list = new AddressListParser(new StringReader(value)).parse();
        if (list.jjtGetNumChildren() != 1) {
            throw new ParseException("Expecting a single address");
        }
        final ASTaddress address = (ASTaddress) list.jjtGetChild(0);
        if (address.firstToken != list.firstToken || address.lastToken != list.lastToken) {
            throw new ParseException("Expecting a single address");
        }
        return fromAddrSpec(addrSpec(address));
    }

    private static ASTaddr_spec addrSpec(ASTaddress address) throws ParseException {
        final Node first = address.jjtGetChild(0);
        if (first instanceof ASTaddr_spec) {
            return (ASTaddr_spec) first;
        }
        if (first instanceof ASTangle_addr) {
            return addrSpec((ASTangle_addr) first);
        }
        if (first instanceof ASTphrase && address.jjtGetNumChildren() == 2
                && address.jjtGetChild(1) instanceof ASTangle_addr) {
            return addrSpec((ASTangle_addr) address.jjtGetChild(1));
        }
        throw new ParseException("Groups are not permitted");
    }

    private static ASTaddr_spec addrSpec(ASTangle_addr angleAddr) throws ParseException {
        if (angleAddr.jjtGetNumChildren() != 1) {
            throw new ParseException("Routes are not permitted");
        }
        return (ASTaddr_spec) angleAddr.jjtGetChild(0);
    }

    private static SieveAddress fromAddrSpec(ASTaddr_spec addrSpec) throws ParseException {
        final ASTlocal_part localPart = (ASTlocal_part) addrSpec.jjtGetChild(0);
        final ASTdomain domain = (ASTdomain) addrSpec.jjtGetChild(1);
        return new SieveAddress(localPart(localPart), domain(domain));
    }

    /**
     * @return the content of the local part, its quotes and quoted pairs removed
     */
    private static String localPart(ASTlocal_part node) throws ParseException {
        final StringBuilder content = new StringBuilder();
        final StringBuilder structure = new StringBuilder();
        Token token = node.firstToken;
        while (true) {
            if (token.kind == AddressListParserConstants.QUOTEDSTRING) {
                // Stands for a word, whatever its content
                structure.append('w');
            } else {
                structure.append(token.image);
            }
            content.append(token.image);
            if (token == node.lastToken) {
                break;
            }
            token = token.next;
        }
        if (!isDottedWords(structure)) {
            throw new ParseException("The words of a local part are separated by single dots");
        }
        checkCharacters(content);
        return content.toString();
    }

    /**
     * @return the domain, a domain literal with its brackets
     */
    private static String domain(ASTdomain node) throws ParseException {
        if (node.firstToken.kind == AddressListParserConstants.DOMAINLITERAL) {
            // RFC 5321 section 4.1.3: the content of an address literal is
            // dcontent, printable US-ASCII but "[", "\\" and "]"
            if (!ADDRESS_LITERAL.matcher(node.firstToken.image).matches()) {
                throw new ParseException("Malformed address literal");
            }
            return node.firstToken.image;
        }
        final StringBuilder content = new StringBuilder();
        Token token = node.firstToken;
        while (true) {
            content.append(token.image);
            if (token == node.lastToken) {
                break;
            }
            token = token.next;
        }
        if (!isDottedWords(content)) {
            throw new ParseException("The labels of a domain are separated by single dots");
        }
        checkCharacters(content);
        return content.toString();
    }

    /**
     * Whether the value is words separated by single dots, a word standing for
     * any run of non-dots. Not a regular expression: a repeated group recurses
     * once per dot, and overflows the stack on a long value.
     */
    private static boolean isDottedWords(CharSequence value) {
        boolean inWord = false;
        for (int i = 0; i < value.length(); i++) {
            final boolean dot = value.charAt(i) == '.';
            if (dot && !inWord) {
                return false;
            }
            inWord = !dot;
        }
        return inWord;
    }

    /** RFC 5322 dot-atom-text, with UTF8-non-ascii */
    private static boolean isDotAtom(String value) {
        return isDottedWords(value) && ATEXT_OR_DOT.matcher(value).matches();
    }

    /**
     * Rejects the controls (C0, DEL and C1), the Unicode line and paragraph
     * separators and the unpaired surrogates.
     */
    private static void checkCharacters(CharSequence content) throws ParseException {
        for (int i = 0; i < content.length(); i++) {
            final char c = content.charAt(i);
            if (c < 0x20 || (c >= 0x7F && c <= 0x9F) || c == 0x2028 || c == 0x2029) {
                throw new ParseException("Control characters are not permitted in an address");
            }
            if (Character.isHighSurrogate(c) && i + 1 < content.length()
                    && Character.isLowSurrogate(content.charAt(i + 1))) {
                i++;
            } else if (Character.isSurrogate(c)) {
                throw new ParseException("Unpaired surrogates are not permitted in an address");
            }
        }
    }

    private final String localPart;

    private final String domain;

    private SieveAddress(String localPart, String domain) {
        this.localPart = localPart;
        this.domain = domain;
    }

    /**
     * @return the content of the local part, its quotes and quoted pairs
     *         removed, not null
     */
    public String getLocalPart() {
        return localPart;
    }

    /**
     * @return the domain, a domain literal with its brackets, not null
     */
    public String getDomain() {
        return domain;
    }

    /**
     * @return the addr-spec, its local part quoted only when it is not a
     *         dot-atom, not null
     */
    public String getAddrSpec() {
        return quotedLocalPart() + "@" + domain;
    }

    /**
     * Identifies the mailbox: the local part is compared by its content and
     * the domain without regard to the case of its ASCII letters (RFC 5321
     * section 2.4).
     *
     * @return the same key for every spelling of the mailbox, not null
     */
    public String getMailboxKey() {
        final StringBuilder key = new StringBuilder(quotedLocalPart()).append('@');
        for (int i = 0; i < domain.length(); i++) {
            final char c = domain.charAt(i);
            key.append(c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c);
        }
        return key.toString();
    }

    private String quotedLocalPart() {
        if (isDotAtom(localPart)) {
            return localPart;
        }
        final StringBuilder quoted = new StringBuilder(localPart.length() + 2).append('"');
        for (int i = 0; i < localPart.length(); i++) {
            final char c = localPart.charAt(i);
            if (c == '"' || c == '\\') {
                quoted.append('\\');
            }
            quoted.append(c);
        }
        return quoted.append('"').toString();
    }
}
