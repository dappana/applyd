package dev.dappana.applyd.drive;

/**
 * Subset of the Drive v3 File resource that this app uses.
 */
public record DriveFile(String id, String name, String mimeType, String webViewLink) {
}
