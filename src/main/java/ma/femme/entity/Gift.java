package ma.femme.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Un elemento de la mesa de regalos (ej: categoría "Electrodomésticos",
// nombre "Nevera", cantidad 1). Las unidades disponibles no se guardan: son
// totalQuantity menos las selecciones (GiftSelection) del regalo.
@Entity
@Table(name = "gift")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Gift {

  // Límites compartidos por las columnas, la validación de los DTO y la
  // importación por archivo, para que no se desincronicen.
  public static final int CATEGORY_MAX_LENGTH = 100;
  public static final int NAME_MAX_LENGTH = 150;
  public static final int MAX_QUANTITY = 1000;

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, length = CATEGORY_MAX_LENGTH)
  private String category;

  @Column(nullable = false, length = NAME_MAX_LENGTH)
  private String name;

  @Column(name = "total_quantity", nullable = false)
  private int totalQuantity;

  @Column(name = "created_at", nullable = false, updatable = false)
  @Builder.Default
  private LocalDateTime createdAt = LocalDateTime.now();

  @Column(name = "updated_at", nullable = false)
  @Builder.Default
  private LocalDateTime updatedAt = LocalDateTime.now();

  @PreUpdate
  void onUpdate() {
    this.updatedAt = LocalDateTime.now();
  }
}
