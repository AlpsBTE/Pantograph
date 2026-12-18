package com.alpsbte.pantograph.protocol;

/** The bytes are not a valid message. */
public final class MalformedMessageException extends Exception {

	public MalformedMessageException(String message) {
		super(message);
	}
}
