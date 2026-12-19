package at.fhtw.swen3.paperless_rest.document.service;

public class DocumentSearchException extends RuntimeException {
    public DocumentSearchException() { super("Document search is temporarily unavailable"); }
}
