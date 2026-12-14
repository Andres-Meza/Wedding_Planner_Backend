package ma.femme.repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ma.femme.entity.GiftSelection;

public interface GiftSelectionRepository extends JpaRepository<GiftSelection, Long> {

  // Unidades elegidas de cada regalo, en una sola consulta (sin N+1).
  interface GiftSelectionCount {
    Long getGiftId();

    long getSelected();
  }

  @Query("select s.gift.id as giftId, count(s) as selected from GiftSelection s group by s.gift.id")
  List<GiftSelectionCount> countByGift();

  // Mismo conteo como mapa: id del regalo -> unidades elegidas.
  default Map<Long, Long> selectedCountByGiftId() {
    return countByGift().stream()
        .collect(Collectors.toMap(GiftSelectionCount::getGiftId, GiftSelectionCount::getSelected));
  }

  long countByGiftId(Long giftId);

  // Trae también el regalo: la vista del invitado muestra su nombre.
  @EntityGraph(attributePaths = "gift")
  Optional<GiftSelection> findByInvitationId(Long invitationId);

  // Panel de admin: cada selección con su invitación, en una sola consulta.
  @EntityGraph(attributePaths = "invitation")
  @Query("select s from GiftSelection s order by s.selectedAt")
  List<GiftSelection> findAllWithInvitation();

  @EntityGraph(attributePaths = "invitation")
  List<GiftSelection> findByGiftIdOrderBySelectedAt(Long giftId);
}
