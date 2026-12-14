package ma.femme.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import ma.femme.dto.AvailableGiftDTO;
import ma.femme.dto.GiftCategoryDTO;
import ma.femme.dto.GuestGiftRegistryDTO;
import ma.femme.dto.SelectedGiftDTO;
import ma.femme.entity.Gift;
import ma.femme.entity.GiftSelection;
import ma.femme.entity.Invitation;
import ma.femme.exception.GiftNotFoundException;
import ma.femme.exception.GiftUnavailableException;
import ma.femme.exception.InvitationNotFoundException;
import ma.femme.repository.GiftRepository;
import ma.femme.repository.GiftSelectionRepository;
import ma.femme.repository.InvitationRepository;

/**
 * Mesa de regalos vista por el invitado (por el token de su invitación).
 *
 * Reglas:
 *   - Una invitación tiene como máximo un regalo; elegir otro lo cambia y el
 *     anterior vuelve a quedar disponible.
 *   - Cada selección consume una unidad; un regalo sin unidades no aparece
 *     en la lista ni se puede elegir.
 *
 * Concurrencia: se bloquea primero la fila de la invitación (serializa sus
 * propias operaciones, por ejemplo un doble clic) y luego la del regalo
 * elegido (serializa a las invitaciones que compiten por él). Con la fila del
 * regalo bloqueada se cuentan sus selecciones y se inserta, así que nunca se
 * entregan más unidades de las que hay. El orden de bloqueo es siempre
 * invitación → regalo y solo se bloquea un regalo, por lo que no hay ciclos
 * que provoquen deadlocks.
 */
@Service
@RequiredArgsConstructor
public class GiftRegistryService {

  private final InvitationRepository invitationRepository;
  private final GiftRepository giftRepository;
  private final GiftSelectionRepository selectionRepository;

  @Transactional(readOnly = true)
  public GuestGiftRegistryDTO getRegistry(UUID token) {
    Long invitationId = invitationRepository.findIdByUniqueToken(token)
        .orElseThrow(() -> new InvitationNotFoundException(token));
    return buildView(invitationId);
  }

  @Transactional
  public GuestGiftRegistryDTO select(UUID token, Long giftId) {
    Invitation invitation = lockInvitation(token);
    Optional<GiftSelection> current = selectionRepository.findByInvitationId(invitation.getId());

    // Volver a elegir el mismo regalo (reintento, doble clic) no hace nada.
    if (current.isPresent() && current.get().getGift().getId().equals(giftId)) {
      return buildView(invitation.getId());
    }

    Gift gift = giftRepository.findByIdForUpdate(giftId)
        .orElseThrow(() -> new GiftNotFoundException(giftId));

    if (selectionRepository.countByGiftId(giftId) >= gift.getTotalQuantity()) {
      throw new GiftUnavailableException(gift.getName());
    }

    LocalDateTime now = LocalDateTime.now();
    if (current.isPresent()) {
      current.get().changeTo(gift, now);
    } else {
      selectionRepository.save(GiftSelection.builder()
          .invitation(invitation)
          .gift(gift)
          .selectedAt(now)
          .build());
    }
    selectionRepository.flush();

    return buildView(invitation.getId());
  }

  // Desistir del regalo sin elegir otro: queda disponible para los demás.
  @Transactional
  public GuestGiftRegistryDTO release(UUID token) {
    Invitation invitation = lockInvitation(token);
    selectionRepository.findByInvitationId(invitation.getId())
        .ifPresent(selectionRepository::delete);
    selectionRepository.flush();
    return buildView(invitation.getId());
  }

  private Invitation lockInvitation(UUID token) {
    return invitationRepository.findForUpdateByUniqueToken(token)
        .orElseThrow(() -> new InvitationNotFoundException(token));
  }

  // Tres consultas fijas (selección propia, regalos y conteos), sin importar
  // cuántos regalos haya.
  private GuestGiftRegistryDTO buildView(Long invitationId) {
    SelectedGiftDTO selected = selectionRepository.findByInvitationId(invitationId)
        .map(SelectedGiftDTO::fromEntity)
        .orElse(null);
    Map<Long, Long> selectedCounts = selectionRepository.selectedCountByGiftId();

    Map<String, List<AvailableGiftDTO>> byCategory = new LinkedHashMap<>();
    for (Gift gift : giftRepository.findAllOrdered()) {
      int available = gift.getTotalQuantity()
          - selectedCounts.getOrDefault(gift.getId(), 0L).intValue();
      boolean ownGift = selected != null && selected.id().equals(gift.getId());

      if (available > 0 && !ownGift) {
        byCategory.computeIfAbsent(gift.getCategory(), key -> new ArrayList<>())
            .add(new AvailableGiftDTO(gift.getId(), gift.getName(), available));
      }
    }

    List<GiftCategoryDTO> categories = byCategory.entrySet().stream()
        .map(entry -> new GiftCategoryDTO(entry.getKey(), entry.getValue()))
        .toList();

    return new GuestGiftRegistryDTO(selected, categories);
  }
}
