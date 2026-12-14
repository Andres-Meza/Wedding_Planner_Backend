package ma.femme.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import ma.femme.entity.Invitation;

public interface InvitationRepository
    extends JpaRepository<Invitation, Long>, JpaSpecificationExecutor<Invitation> {

  // Invitaciones que ya dejaron un mensaje para los novios.
  long countByCoupleMessageIsNotNull();

  // Carga también el menú de cada invitado para no hacer una consulta extra
  // por cada uno al armar la respuesta.
  @EntityGraph(attributePaths = { "guests", "guests.menu" })
  Optional<Invitation> findByUniqueToken(UUID uniqueToken);

  // Listado del panel de administración: invitados y menús en una sola
  // consulta, en orden estable.
  @EntityGraph(attributePaths = { "guests", "guests.menu" })
  List<Invitation> findAllByOrderByIdAsc();

  // Solo el id: la mesa de regalos no necesita los invitados ni sus menús.
  @Query("select i.id from Invitation i where i.uniqueToken = :token")
  Optional<Long> findIdByUniqueToken(@Param("token") UUID token);

  // Bloquea la fila de la invitación (SELECT ... FOR UPDATE) para que sus
  // operaciones sobre la mesa de regalos (elegir, cambiar, desistir) se
  // ejecuten de a una. Sin EntityGraph a propósito: PostgreSQL no admite
  // FOR UPDATE sobre el lado opcional de un LEFT JOIN.
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select i from Invitation i where i.uniqueToken = :token")
  Optional<Invitation> findForUpdateByUniqueToken(@Param("token") UUID token);

  // Invitaciones que todavía no eligieron regalo (panel de admin).
  @Query("""
      select i from Invitation i
      where not exists (select 1 from GiftSelection s where s.invitation = i)
      order by lower(i.referenceName), i.id
      """)
  List<Invitation> findWithoutGiftSelection();
}
