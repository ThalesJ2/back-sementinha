package online.sementinha.backend.drawings;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Um desenho para pintar: a ficha dele. A arte fica em {@link DrawingFiles}. */
@Entity
@Table(name = "drawings")
public class Drawing {

	/** A chave da assinatura: abre todos os desenhos a venda. */
	public static final String ALL = "completa";

	public enum Status {
		ATIVO,
		/** Fora do catalogo. Quem comprou este desenho continua com ele. */
		INATIVO
	}

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;
	private String slug;
	private String title;
	private String bibleReference;
	private String theme;
	private String scene;
	private String invitation;
	private String question;
	private String lessonValue;
	private String lesson;
	private boolean free;
	@Enumerated(EnumType.STRING)
	private Status status;
	private int version;
	private int sortOrder;
	private Instant createdAt;
	private Instant updatedAt;

	protected Drawing() {
	}

	Drawing(String slug, Integer version, Instant now) {
		this.slug = slug;
		this.version = version == null ? 1 : version;
		this.createdAt = now;
	}

	void update(DrawingAdminController.DrawingRequest data, Instant now) {
		this.title = data.title().strip();
		this.bibleReference = data.bibleReference().strip();
		this.theme = data.theme().strip();
		this.scene = data.scene().strip();
		this.invitation = data.invitation().strip();
		this.question = data.question().strip();
		this.lessonValue = data.lessonValue().strip();
		this.lesson = data.lesson().strip();
		this.free = data.free();
		this.status = data.status();
		this.sortOrder = data.sortOrder() == null ? 0 : data.sortOrder();
		this.updatedAt = now;
	}

	void artChanged(Instant now) {
		this.version++;
		this.updatedAt = now;
	}

	/** O que a compra deste desenho libera. */
	public String accessKey() {
		return "desenho-" + slug;
	}

	public boolean isActive() {
		return status == Status.ATIVO;
	}

	public UUID getId() {
		return id;
	}

	public String getSlug() {
		return slug;
	}

	public String getTitle() {
		return title;
	}

	public String getBibleReference() {
		return bibleReference;
	}

	public String getTheme() {
		return theme;
	}

	public String getScene() {
		return scene;
	}

	public String getInvitation() {
		return invitation;
	}

	public String getQuestion() {
		return question;
	}

	public String getLessonValue() {
		return lessonValue;
	}

	public String getLesson() {
		return lesson;
	}

	public boolean isFree() {
		return free;
	}

	public Status getStatus() {
		return status;
	}

	public int getVersion() {
		return version;
	}

	public int getSortOrder() {
		return sortOrder;
	}
}
