package dev.dappana.applyd.user;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * The only table this server persists. Application data lives in the user's own Google Sheet / Drive.
 */
@Entity
@Table(name = "users")
public class User {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(nullable = false, unique = true)
	private String email;

	@Column(name = "google_sub", nullable = false, unique = true)
	private String googleSub;

	@Column(name = "encrypted_refresh_token", nullable = false, columnDefinition = "TEXT")
	private String encryptedRefreshToken;

	@Column(name = "root_folder_id", nullable = false)
	private String rootFolderId;

	@Column(name = "tracker_sheet_id", nullable = false)
	private String trackerSheetId;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@UpdateTimestamp
	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected User() {
	}

	public User(String email, String googleSub, String encryptedRefreshToken, String rootFolderId,
			String trackerSheetId) {
		this.email = email;
		this.googleSub = googleSub;
		this.encryptedRefreshToken = encryptedRefreshToken;
		this.rootFolderId = rootFolderId;
		this.trackerSheetId = trackerSheetId;
	}

	public UUID getId() {
		return id;
	}

	public String getEmail() {
		return email;
	}

	public void setEmail(String email) {
		this.email = email;
	}

	public String getGoogleSub() {
		return googleSub;
	}

	public String getEncryptedRefreshToken() {
		return encryptedRefreshToken;
	}

	public void setEncryptedRefreshToken(String encryptedRefreshToken) {
		this.encryptedRefreshToken = encryptedRefreshToken;
	}

	public String getRootFolderId() {
		return rootFolderId;
	}

	public String getTrackerSheetId() {
		return trackerSheetId;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

}
