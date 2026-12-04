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

package org.apache.jsieve.commands;

import org.apache.jsieve.Arguments;
import org.apache.jsieve.Block;
import org.apache.jsieve.CommandStateManager;
import org.apache.jsieve.SieveContext;
import org.apache.jsieve.StringListArgument;
import org.apache.jsieve.exception.SieveException;
import org.apache.jsieve.mail.ActionRedirect;
import org.apache.jsieve.mail.MailAdapter;
import org.apache.jsieve.parser.address.SieveAddress;
import org.apache.jsieve.parser.generated.address.ParseException;

/**
 * Class Redirect implements the Redirect Command as defined in RFC 3028,
 * section 4.3.
 */
public class Redirect extends AbstractActionCommand {

    /**
     * Constructor for Redirect.
     */
    public Redirect() {
        super();
    }

    /**
     * <p>
     * Add an ActionRedirect to the List of Actions to be performed passing the
     * sole StringList argument as the recipient.
     * </p>
     * <p>
     * Also,
     * 
     * @see org.apache.jsieve.commands.AbstractCommand#executeBasic(MailAdapter,
     *      Arguments, Block, SieveContext)
     *      </p>
     */
    protected Object executeBasic(MailAdapter mail, Arguments arguments,
            Block block, SieveContext context) throws SieveException {
        final SieveAddress recipient = recipient(arguments, context);

        final CommandStateManager state = context.getCommandStateManager();
        if (!state.addRedirect(recipient)) {
            // The address already gets a copy of the mail
            return null;
        }
        if (state.getRedirectCount() > context.getMaxRedirects()) {
            // Each redirect sends a copy of the mail: site policy limits
            // them (RFC 5228 section 2.10.4)
            throw context.getCoordinate().commandException(
                    "Too many redirect actions: at most " + context.getMaxRedirects()
                    + " distinct addresses");
        }
        mail.addAction(new ActionRedirect(recipient.getAddrSpec()));

        return null;
    }

    /**
     * @see org.apache.jsieve.commands.AbstractCommand#validateArguments(Arguments,
     *      SieveContext)
     */
    protected void validateArguments(Arguments arguments, SieveContext context)
            throws SieveException {
        validateSingleStringArguments(arguments, context);
        recipient(arguments, context);
    }

    private SieveAddress recipient(Arguments arguments, SieveContext context)
            throws SieveException {
        final String recipient = ((StringListArgument) arguments
                .getArgumentList().get(0)).getList().get(0);
        try {
            return SieveAddress.parse(recipient);
        } catch (ParseException e) {
            // RFC 5228 section 2.4.2.3: implementations MUST ensure that the
            // addresses are syntactically valid
            throw context.getCoordinate().syntaxException(
                    "Expecting an address to redirect to: " + e.getMessage());
        }
    }

}
