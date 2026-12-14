package ma.femme.entity;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// El regalo que eligió una invitación. Una invitación tiene como máximo una
// fila (invitation_id es UNIQUE); cambiar de regalo actualiza esta fila.
@Entity
@Table(name = "gift_selection")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class GiftSelection {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @OneToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "invitation_id", nullable = false, unique = true, updatable = false)
  private Invitation invitation;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "gift_id", nullable = false)
  private Gift gift;

  @Column(name = "selected_at", nullable = false)
  private LocalDateTime selectedAt;

  // Cambia el regalo elegido (el anterior queda libre automáticamente,
  // porque su disponibilidad se calcula contando selecciones).
  public void changeTo(Gift newGift, LocalDateTime now) {
    this.gift = newGift;
    this.selectedAt = now;
  }

  // Misma conversión que Invitation: la columna es TIMESTAMP sin zona y se
  // escribe con la hora del servidor.
  public Instant selectedAtInstant() {
    return selectedAt.atZone(ZoneId.systemDefault()).toInstant();
  }
}
