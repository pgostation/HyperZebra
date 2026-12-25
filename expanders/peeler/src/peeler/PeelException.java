// SPDX-License-Identifier: MIT
// Java port of Peeler (https://github.com/pappadf/peeler), Copyright (c) 2026 pappadf.
package peeler;

import java.io.IOException;

/** A format that cannot be read: damaged data, an unsupported method, an encrypted entry. */
public class PeelException extends IOException {
	private static final long serialVersionUID=1L;
	public PeelException(String message){super(message);}
}
