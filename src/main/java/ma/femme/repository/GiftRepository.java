package ma.femme.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import ma.femme.entity.Gift;

public interface GiftRepository extends JpaRepository<Gift, Long> {

  // Orden de presentación: por categoría y, dentro de ella, por nombre.
  @Query("select g from Gift g order by lower(g.category), lower(g.name)")
  List<Gift> findAllOrdered();

  // SELECT ... FOR UPDATE sobre la fila del regalo: serializa a quienes
  // intentan elegirlo (o editarlo) al mismo tiempo. Es la base del control de
  // concurrencia: contar selecciones e insertar ocurre con la fila bloqueada.
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select g from Gift g where g.id = :id")
  Optional<Gift> findByIdForUpdate(@Param("id") Long id);

  // Bloquea todo el catálogo durante una importación (puede cambiar
  // cantidades de muchos regalos a la vez).
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select g from Gift g order by g.id")
  List<Gift> findAllForUpdate();

  // Escritura ya usada para esa categoría (sin importar mayúsculas) por otro
  // regalo, para no partir una categoría en dos ("Cocina" / "cocina").
  @Query("""
      select g.category from Gift g
      where lower(g.category) = lower(:category) and g.id <> :excludeId
      order by g.id
      """)
  List<String> findCategorySpelling(
      @Param("category") String category, @Param("excludeId") Long excludeId);

  boolean existsByCategoryIgnoreCaseAndNameIgnoreCase(String category, String name);

  boolean existsByCategoryIgnoreCaseAndNameIgnoreCaseAndIdNot(
      String category, String name, Long id);
}
