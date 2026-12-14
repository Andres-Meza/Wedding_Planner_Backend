package ma.femme.service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import lombok.RequiredArgsConstructor;
import ma.femme.dto.AdminGiftDTO;
import ma.femme.dto.AdminGiftOverviewDTO;
import ma.femme.dto.GiftChooserDTO;
import ma.femme.dto.GiftImportResultDTO;
import ma.femme.dto.InvitationSummaryDTO;
import ma.femme.dto.SaveGiftRequest;
import ma.femme.entity.Gift;
import ma.femme.exception.GiftImportException;
import ma.femme.exception.GiftInUseException;
import ma.femme.exception.GiftNotFoundException;
import ma.femme.importing.GiftFileParser;
import ma.femme.importing.GiftFileParser.GiftRow;
import ma.femme.repository.GiftRepository;
import ma.femme.repository.GiftSelectionRepository;
import ma.femme.repository.InvitationRepository;

// Gestión de la mesa de regalos desde el panel de admin: vista completa,
// alta/edición/eliminación manual e importación por archivo.
@Service
@RequiredArgsConstructor
public class AdminGiftService {

  // Id que no existe: "ningún regalo a excluir" al buscar la categoría.
  private static final Long NO_GIFT = -1L;

  private final GiftRepository giftRepository;
  private final GiftSelectionRepository selectionRepository;
  private final InvitationRepository invitationRepository;
  private final GiftFileParser fileParser;

  // Tres consultas fijas: regalos, selecciones (con su invitación) e
  // invitaciones sin regalo.
  @Transactional(readOnly = true)
  public AdminGiftOverviewDTO overview() {
    List<Gift> gifts = giftRepository.findAllOrdered();
    Map<Long, List<GiftChooserDTO>> choosersByGift = selectionRepository.findAllWithInvitation()
        .stream()
        .collect(Collectors.groupingBy(
            selection -> selection.getGift().getId(),
            Collectors.mapping(GiftChooserDTO::fromEntity, Collectors.toList())));

    List<AdminGiftDTO> giftDtos = gifts.stream()
        .map(gift -> AdminGiftDTO.of(gift, choosersByGift.getOrDefault(gift.getId(), List.of())))
        .toList();

    List<InvitationSummaryDTO> withoutGift = invitationRepository.findWithoutGiftSelection()
        .stream()
        .map(InvitationSummaryDTO::fromEntity)
        .toList();

    List<String> categories = gifts.stream().map(Gift::getCategory).distinct().toList();
    int totalUnits = giftDtos.stream().mapToInt(AdminGiftDTO::totalQuantity).sum();
    int selectedUnits = giftDtos.stream().mapToInt(AdminGiftDTO::selectedCount).sum();
    int availableUnits = giftDtos.stream().mapToInt(AdminGiftDTO::available).sum();

    return new AdminGiftOverviewDTO(
        giftDtos,
        withoutGift,
        categories,
        totalUnits,
        selectedUnits,
        availableUnits,
        // Cada invitación tiene a lo sumo una selección: unidades elegidas =
        // invitaciones con regalo.
        selectedUnits);
  }

  @Transactional
  public AdminGiftDTO create(SaveGiftRequest request) {
    String name = requireLabel(request.name(), "el nombre");
    String category = canonicalCategory(requireLabel(request.category(), "la categoría"), NO_GIFT);

    if (giftRepository.existsByCategoryIgnoreCaseAndNameIgnoreCase(category, name)) {
      throw duplicate(category, name);
    }

    Gift gift = giftRepository.save(Gift.builder()
        .category(category)
        .name(name)
        .totalQuantity(request.quantity())
        .build());

    return AdminGiftDTO.of(gift, List.of());
  }

  @Transactional
  public AdminGiftDTO update(Long id, SaveGiftRequest request) {
    // Bloqueado: nadie puede elegirlo mientras se cambia su cantidad.
    Gift gift = lockGift(id);
    String name = requireLabel(request.name(), "el nombre");
    String category = canonicalCategory(requireLabel(request.category(), "la categoría"), id);

    if (giftRepository.existsByCategoryIgnoreCaseAndNameIgnoreCaseAndIdNot(category, name, id)) {
      throw duplicate(category, name);
    }

    List<GiftChooserDTO> chosenBy = selectionRepository.findByGiftIdOrderBySelectedAt(id).stream()
        .map(GiftChooserDTO::fromEntity)
        .toList();
    if (request.quantity() < chosenBy.size()) {
      throw new IllegalArgumentException("«" + gift.getName() + "» ya lo eligieron "
          + chosenBy.size() + " invitaciones: la cantidad no puede ser menor que "
          + chosenBy.size() + ".");
    }

    gift.setCategory(category);
    gift.setName(name);
    gift.setTotalQuantity(request.quantity());

    return AdminGiftDTO.of(gift, chosenBy);
  }

  @Transactional
  public void delete(Long id) {
    Gift gift = lockGift(id);
    long selections = selectionRepository.countByGiftId(id);
    if (selections > 0) {
      throw new GiftInUseException(gift.getName(), selections);
    }
    giftRepository.delete(gift);
  }

  /**
   * Importa (o actualiza) la lista desde un .xlsx o .csv. Un regalo con la
   * misma categoría y nombre que uno existente actualiza su cantidad; los
   * demás se crean. Todo o nada: con un solo error no se guarda ninguna fila.
   */
  @Transactional
  public GiftImportResultDTO importFile(MultipartFile file) {
    if (file == null || file.isEmpty()) {
      throw new GiftImportException("Selecciona un archivo para importar.");
    }
    // Se rechaza por tamaño antes de leer el contenido a memoria.
    if (file.getSize() > GiftFileParser.MAX_FILE_BYTES) {
      throw new GiftImportException("El archivo supera el tamaño máximo de 1 MB.");
    }

    List<GiftRow> rows;
    try {
      rows = fileParser.parse(file.getOriginalFilename(), file.getBytes());
    } catch (IOException e) {
      throw new GiftImportException("No pudimos leer el archivo. Intenta subirlo de nuevo.");
    }

    return applyImport(rows);
  }

  private GiftImportResultDTO applyImport(List<GiftRow> rows) {
    // Bloquea el catálogo: mientras se importa nadie puede elegir regalos.
    List<Gift> existing = giftRepository.findAllForUpdate();
    Map<Long, Long> selectedCounts = selectionRepository.selectedCountByGiftId();

    Map<String, Gift> giftsByKey = new HashMap<>();
    Map<String, String> categorySpelling = new HashMap<>();
    for (Gift gift : existing) {
      giftsByKey.put(key(gift.getCategory(), gift.getName()), gift);
      categorySpelling.putIfAbsent(gift.getCategory().toLowerCase(Locale.ROOT), gift.getCategory());
    }

    List<String> errors = new ArrayList<>();
    List<Gift> toCreate = new ArrayList<>();
    int updated = 0;

    for (GiftRow row : rows) {
      Gift gift = giftsByKey.get(key(row.category(), row.name()));

      if (gift == null) {
        String category = categorySpelling.computeIfAbsent(
            row.category().toLowerCase(Locale.ROOT), lower -> row.category());
        toCreate.add(Gift.builder()
            .category(category)
            .name(row.name())
            .totalQuantity(row.quantity())
            .build());
        continue;
      }

      long selected = selectedCounts.getOrDefault(gift.getId(), 0L);
      if (row.quantity() < selected) {
        errors.add("Fila " + row.rowNumber() + ": «" + gift.getName() + "» ya lo eligieron "
            + selected + " invitaciones; la cantidad no puede ser menor que " + selected + ".");
      } else if (gift.getTotalQuantity() != row.quantity()) {
        gift.setTotalQuantity(row.quantity());
        updated++;
      }
    }

    // La excepción revierte la transacción, incluidos los cambios de arriba.
    if (!errors.isEmpty()) {
      throw new GiftImportException(errors);
    }

    giftRepository.saveAll(toCreate);
    return new GiftImportResultDTO(toCreate.size(), updated);
  }

  private Gift lockGift(Long id) {
    return giftRepository.findByIdForUpdate(id).orElseThrow(() -> new GiftNotFoundException(id));
  }

  private String canonicalCategory(String category, Long excludeId) {
    return giftRepository.findCategorySpelling(category, excludeId).stream()
        .findFirst()
        .orElse(category);
  }

  private static String requireLabel(String raw, String field) {
    String value = GiftText.normalizeLabel(raw);
    if (value == null) {
      throw new IllegalArgumentException("Escribe " + field + " del regalo.");
    }
    return value;
  }

  private static IllegalArgumentException duplicate(String category, String name) {
    return new IllegalArgumentException(
        "Ya existe «" + name + "» en la categoría «" + category + "».");
  }

  private static String key(String category, String name) {
    return (category + "\u0000" + name).toLowerCase(Locale.ROOT);
  }
}
