package pe.idat.ferreteria.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import pe.idat.ferreteria.model.Correlativo;

public interface CorrelativoRepository extends JpaRepository<Correlativo, String> {

    /** SELECT ... FOR UPDATE: otra venta de la misma serie espera hasta que esta termine. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Correlativo c where c.serie = :serie")
    Optional<Correlativo> bloquear(@Param("serie") String serie);
}
