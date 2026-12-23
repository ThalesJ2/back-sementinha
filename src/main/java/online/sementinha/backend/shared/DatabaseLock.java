package online.sementinha.backend.shared;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Uma chave por vez, em todas as instancias; o banco solta sozinho no fim da transacao. */
@Component
public class DatabaseLock {

	private final JdbcClient jdbc;

	public DatabaseLock(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public void acquire(String key) {
		jdbc.sql("select pg_advisory_xact_lock(hashtextextended(:key, 0))").param("key", key).query(row -> {
		});
	}
}
