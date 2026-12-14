package ma.femme.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ma.femme.dto.GuestGiftRegistryDTO;
import ma.femme.entity.Gift;
import ma.femme.entity.GiftSelection;
import ma.femme.entity.Invitation;
import ma.femme.entity.InvitationType;
import ma.femme.exception.GiftNotFoundException;
import ma.femme.exception.GiftUnavailableException;
import ma.femme.exception.InvitationNotFoundException;
import ma.femme.repository.GiftRepository;
import ma.femme.repository.GiftSelectionRepository;
import ma.femme.repository.InvitationRepository;

// Reglas de negocio con repositorios simulados. La concurrencia real (FOR
// UPDATE en PostgreSQL) se prueba en GiftRegistryIntegrationTest.
class GiftRegistryServiceTest {

  private final UUID token = UUID.randomUUID();
  private final Invitation invitation = Invitation.builder()
      .id(1L).type(InvitationType.FAMILY).referenceName("Familia Pérez").uniqueToken(token).build();
  private final Gift fridge = Gift.builder()
      .id(10L).category("Electrodomésticos").name("Nevera").totalQuantity(1).build();
  private final Gift pots = Gift.builder()
      .id(20L).category("Cocina").name("Juego de ollas").totalQuantity(2).build();

  private InvitationRepository invitations;
  private GiftRepository gifts;
  private GiftSelectionRepository selections;
  private GiftRegistryService service;

  @BeforeEach
  void setUp() {
    invitations = mock(InvitationRepository.class);
    gifts = mock(GiftRepository.class);
    selections = mock(GiftSelectionRepository.class);
    service = new GiftRegistryService(invitations, gifts, selections);

    when(invitations.findForUpdateByUniqueToken(token)).thenReturn(Optional.of(invitation));
    when(invitations.findIdByUniqueToken(token)).thenReturn(Optional.of(1L));
    when(gifts.findAllOrdered()).thenReturn(List.of(pots, fridge));
    when(gifts.findByIdForUpdate(10L)).thenReturn(Optional.of(fridge));
    when(gifts.findByIdForUpdate(20L)).thenReturn(Optional.of(pots));
    when(selections.selectedCountByGiftId()).thenReturn(Map.of());
    when(selections.findByInvitationId(1L)).thenReturn(Optional.empty());
  }

  @Test
  void groupsAvailableGiftsByCategoryAndHidesSoldOutOnes() {
    when(selections.selectedCountByGiftId()).thenReturn(Map.of(10L, 1L, 20L, 1L));

    GuestGiftRegistryDTO view = service.getRegistry(token);

    assertThat(view.selected()).isNull();
    assertThat(view.categories()).singleElement().satisfies(category -> {
      assertThat(category.category()).isEqualTo("Cocina");
      assertThat(category.gifts()).singleElement().satisfies(gift -> {
        assertThat(gift.name()).isEqualTo("Juego de ollas");
        assertThat(gift.available()).isEqualTo(1);
      });
    });
  }

  @Test
  void selectingAnAvailableGiftSavesTheSelection() {
    when(selections.countByGiftId(10L)).thenReturn(0L);

    service.select(token, 10L);

    verify(selections).save(any(GiftSelection.class));
    verify(selections).flush();
  }

  @Test
  void aSoldOutGiftCannotBeSelected() {
    when(selections.countByGiftId(10L)).thenReturn(1L);

    assertThatThrownBy(() -> service.select(token, 10L))
        .isInstanceOf(GiftUnavailableException.class)
        .hasMessageContaining("Nevera");
    verify(selections, never()).save(any());
  }

  @Test
  void changingTheGiftReusesTheInvitationSelection() {
    GiftSelection current = GiftSelection.builder()
        .id(5L).invitation(invitation).gift(fridge).selectedAt(LocalDateTime.now()).build();
    when(selections.findByInvitationId(1L)).thenReturn(Optional.of(current));
    when(selections.countByGiftId(20L)).thenReturn(1L);

    GuestGiftRegistryDTO view = service.select(token, 20L);

    assertThat(current.getGift()).isSameAs(pots);
    assertThat(view.selected().name()).isEqualTo("Juego de ollas");
    verify(selections, never()).save(any());
  }

  @Test
  void selectingTheSameGiftAgainChangesNothing() {
    GiftSelection current = GiftSelection.builder()
        .id(5L).invitation(invitation).gift(fridge).selectedAt(LocalDateTime.now()).build();
    when(selections.findByInvitationId(1L)).thenReturn(Optional.of(current));

    GuestGiftRegistryDTO view = service.select(token, 10L);

    assertThat(view.selected().name()).isEqualTo("Nevera");
    // Su propio regalo no aparece en la lista de disponibles.
    assertThat(view.categories()).extracting("category").containsExactly("Cocina");
    verify(gifts, never()).findByIdForUpdate(any());
  }

  @Test
  void unknownGiftsAndTokensAreRejected() {
    when(gifts.findByIdForUpdate(99L)).thenReturn(Optional.empty());
    UUID unknown = UUID.randomUUID();
    when(invitations.findForUpdateByUniqueToken(unknown)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.select(token, 99L)).isInstanceOf(GiftNotFoundException.class);
    assertThatThrownBy(() -> service.select(unknown, 10L))
        .isInstanceOf(InvitationNotFoundException.class);
    assertThatThrownBy(() -> service.release(unknown))
        .isInstanceOf(InvitationNotFoundException.class);
  }

  @Test
  void releasingDeletesTheSelection() {
    GiftSelection current = GiftSelection.builder()
        .id(5L).invitation(invitation).gift(fridge).selectedAt(LocalDateTime.now()).build();
    when(selections.findByInvitationId(1L)).thenReturn(Optional.of(current), Optional.empty());

    GuestGiftRegistryDTO view = service.release(token);

    verify(selections).delete(current);
    assertThat(view.selected()).isNull();
  }
}
