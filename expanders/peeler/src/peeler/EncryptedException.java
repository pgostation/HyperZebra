// SPDX-License-Identifier: MIT
// Part of the Java port of Peeler for HyperZebra.
package peeler;

/** A password-protected (encrypted) archive or entry: Peeler does not decrypt them. HyperZebra tells it by the class name. */
public final class EncryptedException extends PeelException {
	private static final long serialVersionUID=1L;
	public EncryptedException(){super("Encrypted (password-protected) archives cannot be expanded.");}
}
