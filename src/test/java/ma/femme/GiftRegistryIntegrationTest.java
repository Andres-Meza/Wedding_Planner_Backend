package ma.femme;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import ma.femme.entity.Gift;
import ma.femme.entity.Invitation;
import ma.femme.entity.InvitationType;
import ma.femme.exception.GiftUnavailableException;
import ma.femme.repository.GiftRepository;
import ma.femme.repository.GiftSelectionRepository;
import ma.femme.repository.InvitationRepository;
import ma.femme.service.GiftRegistryService;

/**
 * Mesa de regalos de punta a punta: HTTP (MockMvc + Spring Security) sobre
 * PostgreSQL real con las migraciones de Flyway. Así se prueban de verdad los
 * bloqueos FOR UPDATE, las restricciones de la base y las reglas de acceso.
 * Requiere Docker; sin Docker la clase se omite.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class GiftRegistryIntegrationTest {

  private static final String ADMIN_USER = "admin";
  private static final String ADMIN_PASSWORD = "s3cret-test";

  @Container
  static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("app.admin.username", () -> ADMIN_USER);
    registry.add("app.admin.password", () -> ADMIN_PASSWORD);
    registry.add("app.cors.allowed-origins", () -> "http://localhost:4200");
  }

  @Autowired
  private MockMvc mvc;

  @Autowired
  private GiftRepository giftRepository;

  @Autowired
  private GiftSelectionRepository selectionRepository;

  @Autowired
  private InvitationRepository invitationRepository;

  @Autowired
  private GiftRegistryService giftRegistryService;

  @BeforeEach
  void cleanDatabase() {
    selectionRepository.deleteAllInBatch();
    giftRepository.deleteAllInBatch();
    invitationRepository.deleteAll();
  }

  // --- Vista y selección del invitado ----------------------------------------

  @Test
  void guestSeesOnlyAvailableGiftsGroupedByCategory() throws Exception {
    Gift fridge = gift("Electrodomésticos", "Nevera", 1);
    gift("Electrodomésticos", "Licuadora", 2);
    gift("Cocina", "Juego de ollas", 1);
    Invitation perez = invitation("Familia Pérez");
    Invitation gomez = invitation("Familia Gómez");

    select(perez, fridge).andExpect(status().isOk())
        .andExpect(jsonPath("$.selected.name").value("Nevera"))
        .andExpect(jsonPath("$.selected.category").value("Electrodomésticos"));

    mvc.perform(get(giftsUrl(gomez)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.selected").value(nullValue()))
        .andExpect(jsonPath("$.categories", hasSize(2)))
        .andExpect(jsonPath("$.categories[0].category").value("Cocina"))
        .andExpect(jsonPath("$.categories[1].category").value("Electrodomésticos"))
        .andExpect(jsonPath("$.categories[1].gifts", hasSize(1)))
        .andExpect(jsonPath("$.categories[1].gifts[0].name").value("Licuadora"))
        .andExpect(jsonPath("$.categories[1].gifts[0].available").value(2))
        // El invitado nunca ve quién eligió qué.
        .andExpect(content().string(not(containsString("Familia Pérez"))))
        .andExpect(content().string(not(containsString("chosenBy"))));
  }

  @Test
  void aGiftWithSeveralUnitsIsHiddenOnlyWhenItRunsOut() throws Exception {
    Gift blender = gift("Electrodomésticos", "Licuadora", 2);
    Invitation first = invitation("Ana");
    Invitation second = invitation("Luis");
    Invitation third = invitation("Marta");

    select(first, blender).andExpect(status().isOk());
    mvc.perform(get(giftsUrl(third)))
        .andExpect(jsonPath("$.categories[0].gifts[0].available").value(1));

    select(second, blender).andExpect(status().isOk());
    mvc.perform(get(giftsUrl(third)))
        .andExpect(jsonPath("$.categories", hasSize(0)));

    select(third, blender)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(containsString("ya no está disponible")));
    assertThat(selectionRepository.countByGiftId(blender.getId())).isEqualTo(2);
  }

  @Test
  void changingTheGiftFreesThePreviousOne() throws Exception {
    Gift fridge = gift("Electrodomésticos", "Nevera", 1);
    Gift pots = gift("Cocina", "Juego de ollas", 1);
    Invitation perez = invitation("Familia Pérez");
    Invitation gomez = invitation("Familia Gómez");

    select(perez, fridge).andExpect(status().isOk());
    select(perez, pots).andExpect(status().isOk())
        .andExpect(jsonPath("$.selected.name").value("Juego de ollas"))
        // Su propio regalo no se repite en la lista; la nevera volvió.
        .andExpect(jsonPath("$.categories", hasSize(1)))
        .andExpect(jsonPath("$.categories[0].gifts[0].name").value("Nevera"));

    mvc.perform(get(giftsUrl(gomez)))
        .andExpect(jsonPath("$.categories", hasSize(1)))
        .andExpect(jsonPath("$.categories[0].gifts[0].name").value("Nevera"));
    assertThat(selectionRepository.count()).isEqualTo(1);
  }

  @Test
  void choosingTheSameGiftAgainIsIdempotent() throws Exception {
    Gift fridge = gift("Electrodomésticos", "Nevera", 1);
    Invitation perez = invitation("Familia Pérez");

    select(perez, fridge).andExpect(status().isOk());
    select(perez, fridge).andExpect(status().isOk())
        .andExpect(jsonPath("$.selected.name").value("Nevera"));
    assertThat(selectionRepository.count()).isEqualTo(1);
  }

  @Test
  void releasingTheGiftMakesItAvailableAgain() throws Exception {
    Gift fridge = gift("Electrodomésticos", "Nevera", 1);
    Invitation perez = invitation("Familia Pérez");

    select(perez, fridge).andExpect(status().isOk());
    mvc.perform(delete(giftsUrl(perez) + "/selection"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.selected").value(nullValue()))
        .andExpect(jsonPath("$.categories[0].gifts[0].name").value("Nevera"));
    assertThat(selectionRepository.count()).isZero();
  }

  @Test
  void invalidGuestRequestsReturnClearErrors() throws Exception {
    Invitation perez = invitation("Familia Pérez");

    mvc.perform(get("/rsvp/" + UUID.randomUUID() + "/gifts")).andExpect(status().isNotFound());
    mvc.perform(put(giftsUrl(perez) + "/selection")
        .contentType(MediaType.APPLICATION_JSON).content("{\"giftId\": 999999}"))
        .andExpect(status().isNotFound());
    mvc.perform(put(giftsUrl(perez) + "/selection")
        .contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isBadRequest());
    mvc.perform(put(giftsUrl(perez) + "/selection")
        .contentType(MediaType.APPLICATION_JSON).content("{\"giftId\": \"abc\"}"))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/rsvp/not-a-uuid/gifts")).andExpect(status().isBadRequest());
  }

  // --- Concurrencia ------------------------------------------------------------

  @Test
  void theLastUnitGoesToExactlyOneInvitationUnderContention() throws Exception {
    Gift fridge = gift("Electrodomésticos", "Nevera", 1);
    List<Invitation> invitations = invitations(10);

    List<Outcome> outcomes = raceToSelect(invitations, fridge);

    assertThat(outcomes).filteredOn(o -> o == Outcome.SELECTED).hasSize(1);
    assertThat(outcomes).filteredOn(o -> o == Outcome.UNAVAILABLE).hasSize(9);
    assertThat(selectionRepository.countByGiftId(fridge.getId())).isEqualTo(1);
  }

  @Test
  void neverHandsOutMoreUnitsThanExist() throws Exception {
    Gift towels = gift("Hogar", "Toallas", 3);
    List<Invitation> invitations = invitations(10);

    List<Outcome> outcomes = raceToSelect(invitations, towels);

    assertThat(outcomes).filteredOn(o -> o == Outcome.SELECTED).hasSize(3);
    assertThat(outcomes).filteredOn(o -> o == Outcome.UNAVAILABLE).hasSize(7);
    assertThat(selectionRepository.countByGiftId(towels.getId())).isEqualTo(3);
  }

  @Test
  void concurrentChangesOfOneInvitationKeepASingleSelection() throws Exception {
    Invitation perez = invitation("Familia Pérez");
    List<Gift> gifts = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      gifts.add(gift("Hogar", "Regalo " + i, 1));
    }

    List<Callable<Outcome>> tasks = gifts.stream()
        .<Callable<Outcome>>map(g -> () -> {
          giftRegistryService.select(perez.getUniqueToken(), g.getId());
          return Outcome.SELECTED;
        })
        .toList();

    assertThat(runConcurrently(tasks)).containsOnly(Outcome.SELECTED);
    assertThat(selectionRepository.count()).isEqualTo(1);
  }

  // --- Permisos ----------------------------------------------------------------

  @Test
  void adminEndpointsRequireTheAdminCredentials() throws Exception {
    mvc.perform(get("/admin/gifts")).andExpect(status().isUnauthorized());
    mvc.perform(get("/admin/gifts").header("Authorization", basic(ADMIN_USER, "wrong")))
        .andExpect(status().isUnauthorized());
    mvc.perform(post("/admin/gifts").contentType(MediaType.APPLICATION_JSON)
        .content(giftJson("Cocina", "Ollas", 1)))
        .andExpect(status().isUnauthorized());
    mvc.perform(admin(get("/admin/gifts"))).andExpect(status().isOk());
    assertThat(giftRepository.count()).isZero();
  }

  @Test
  void aGuestTokenOnlyActsOnItsOwnInvitation() throws Exception {
    Gift fridge = gift("Electrodomésticos", "Nevera", 1);
    Gift pots = gift("Cocina", "Juego de ollas", 1);
    Invitation perez = invitation("Familia Pérez");
    Invitation gomez = invitation("Familia Gómez");
    select(perez, fridge).andExpect(status().isOk());

    // Gómez desiste y elige con SU token: la selección de Pérez no se toca.
    mvc.perform(delete(giftsUrl(gomez) + "/selection")).andExpect(status().isOk());
    select(gomez, pots).andExpect(status().isOk());

    mvc.perform(get(giftsUrl(perez)))
        .andExpect(jsonPath("$.selected.name").value("Nevera"));
    assertThat(selectionRepository.count()).isEqualTo(2);
  }

  // --- Administración ------------------------------------------------------------

  @Test
  void overviewShowsWhoChoseEachGiftAndWhoHasNotChosenYet() throws Exception {
    Gift fridge = gift("Electrodomésticos", "Nevera", 1);
    gift("Cocina", "Juego de ollas", 2);
    Invitation perez = invitation("Familia Pérez");
    invitation("Familia Gómez");
    select(perez, fridge).andExpect(status().isOk());

    mvc.perform(admin(get("/admin/gifts")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.gifts", hasSize(2)))
        .andExpect(jsonPath("$.gifts[1].name").value("Nevera"))
        .andExpect(jsonPath("$.gifts[1].available").value(0))
        .andExpect(jsonPath("$.gifts[1].chosenBy[0].referenceName").value("Familia Pérez"))
        .andExpect(jsonPath("$.gifts[0].chosenBy", hasSize(0)))
        .andExpect(jsonPath("$.invitationsWithoutGift", hasSize(1)))
        .andExpect(jsonPath("$.invitationsWithoutGift[0].referenceName").value("Familia Gómez"))
        .andExpect(jsonPath("$.categories", hasSize(2)))
        .andExpect(jsonPath("$.totalUnits").value(3))
        .andExpect(jsonPath("$.selectedUnits").value(1))
        .andExpect(jsonPath("$.availableUnits").value(2))
        .andExpect(jsonPath("$.invitationsWithGift").value(1))
        // Nunca se exponen tokens ni datos de contacto.
        .andExpect(content().string(not(containsString(perez.getUniqueToken().toString()))));
  }

  @Test
  void manualCrudValidatesAndProtectsChosenGifts() throws Exception {
    gift("Cocina", "Juego de ollas", 1);

    mvc.perform(admin(post("/admin/gifts")).contentType(MediaType.APPLICATION_JSON)
        .content(giftJson("  cocina ", "Sartén   grande", 2)))
        .andExpect(status().isCreated())
        // Reutiliza la escritura de la categoría existente y limpia espacios.
        .andExpect(jsonPath("$.category").value("Cocina"))
        .andExpect(jsonPath("$.name").value("Sartén grande"));

    mvc.perform(admin(post("/admin/gifts")).contentType(MediaType.APPLICATION_JSON)
        .content(giftJson("COCINA", "juego de OLLAS", 1)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value(containsString("Ya existe")));
    mvc.perform(admin(post("/admin/gifts")).contentType(MediaType.APPLICATION_JSON)
        .content(giftJson("", "Algo", 0)))
        .andExpect(status().isBadRequest());

    Gift fridge = gift("Electrodomésticos", "Nevera", 2);
    select(invitation("Ana"), fridge).andExpect(status().isOk());
    select(invitation("Luis"), fridge).andExpect(status().isOk());

    mvc.perform(admin(put("/admin/gifts/" + fridge.getId())).contentType(MediaType.APPLICATION_JSON)
        .content(giftJson("Electrodomésticos", "Nevera", 1)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value(containsString("no puede ser menor que 2")));
    mvc.perform(admin(put("/admin/gifts/" + fridge.getId())).contentType(MediaType.APPLICATION_JSON)
        .content(giftJson("Electrodomésticos", "Nevera grande", 3)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.available").value(1))
        .andExpect(jsonPath("$.chosenBy", hasSize(2)));

    mvc.perform(admin(delete("/admin/gifts/" + fridge.getId())))
        .andExpect(status().isConflict());
    mvc.perform(admin(delete("/admin/gifts/999999"))).andExpect(status().isNotFound());
  }

  @Test
  void importsACsvAndUpdatesExistingGifts() throws Exception {
    gift("Cocina", "Juego de ollas", 1);
    String csv = "Categoría;Nombre;Cantidad\n"
        + "Electrodomésticos;Nevera;1\n"
        + "cocina;JUEGO DE OLLAS;4\n"
        + "Cocina;Vajilla;2\n";

    mvc.perform(admin(multipart("/admin/gifts/import").file(csvFile("regalos.csv", csv))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.created").value(2))
        .andExpect(jsonPath("$.updated").value(1));

    assertThat(giftRepository.findAllOrdered())
        .extracting(Gift::getCategory, Gift::getName, Gift::getTotalQuantity)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple("Cocina", "Juego de ollas", 4),
            org.assertj.core.groups.Tuple.tuple("Cocina", "Vajilla", 2),
            org.assertj.core.groups.Tuple.tuple("Electrodomésticos", "Nevera", 1));
  }

  @Test
  void anInvalidImportReportsEveryErrorAndSavesNothing() throws Exception {
    Gift fridge = gift("Electrodomésticos", "Nevera", 2);
    select(invitation("Ana"), fridge).andExpect(status().isOk());
    select(invitation("Luis"), fridge).andExpect(status().isOk());

    String csv = "categoria,nombre,cantidad\n"
        + "Cocina,Vajilla,2\n"
        + "Electrodomésticos,Nevera,1\n";

    mvc.perform(admin(multipart("/admin/gifts/import").file(csvFile("regalos.csv", csv))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors", hasSize(1)))
        .andExpect(jsonPath("$.errors[0]").value(containsString("Fila 3")));
    assertThat(giftRepository.count()).isEqualTo(1);

    mvc.perform(admin(multipart("/admin/gifts/import")
        .file(new MockMultipartFile("file", "regalos.pdf", "application/pdf", new byte[] { 1 }))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0]").value(containsString(".xlsx o .csv")));
    mvc.perform(admin(multipart("/admin/gifts/import")))
        .andExpect(status().isBadRequest());
  }

  // --- Utilidades ----------------------------------------------------------------

  private enum Outcome { SELECTED, UNAVAILABLE }

  private List<Outcome> raceToSelect(List<Invitation> invitations, Gift gift) throws Exception {
    List<Callable<Outcome>> tasks = invitations.stream()
        .<Callable<Outcome>>map(invitation -> () -> {
          try {
            giftRegistryService.select(invitation.getUniqueToken(), gift.getId());
            return Outcome.SELECTED;
          } catch (GiftUnavailableException e) {
            return Outcome.UNAVAILABLE;
          }
        })
        .toList();
    return runConcurrently(tasks);
  }

  // Arranca todas las tareas a la vez (misma señal de salida).
  private List<Outcome> runConcurrently(List<Callable<Outcome>> tasks) throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
    CountDownLatch start = new CountDownLatch(1);
    try {
      List<Future<Outcome>> futures = new ArrayList<>();
      for (Callable<Outcome> task : tasks) {
        futures.add(pool.submit(() -> {
          start.await();
          return task.call();
        }));
      }
      start.countDown();
      List<Outcome> outcomes = new ArrayList<>();
      for (Future<Outcome> future : futures) {
        outcomes.add(future.get());
      }
      return outcomes;
    } finally {
      pool.shutdownNow();
    }
  }

  private org.springframework.test.web.servlet.ResultActions select(Invitation invitation, Gift gift)
      throws Exception {
    return mvc.perform(put(giftsUrl(invitation) + "/selection")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"giftId\": " + gift.getId() + "}"));
  }

  private <B extends AbstractMockHttpServletRequestBuilder<B>> B admin(B request) {
    return request.header("Authorization", basic(ADMIN_USER, ADMIN_PASSWORD));
  }

  private static String basic(String user, String password) {
    return "Basic " + Base64.getEncoder()
        .encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
  }

  private static String giftsUrl(Invitation invitation) {
    return "/rsvp/" + invitation.getUniqueToken() + "/gifts";
  }

  private static String giftJson(String category, String name, int quantity) {
    return "{\"category\": \"" + category + "\", \"name\": \"" + name
        + "\", \"quantity\": " + quantity + "}";
  }

  private static MockMultipartFile csvFile(String filename, String content) {
    return new MockMultipartFile(
        "file", filename, "text/csv", content.getBytes(StandardCharsets.UTF_8));
  }

  private Gift gift(String category, String name, int quantity) {
    return giftRepository.save(Gift.builder()
        .category(category).name(name).totalQuantity(quantity).build());
  }

  private Invitation invitation(String referenceName) {
    return invitationRepository.save(Invitation.builder()
        .type(InvitationType.FAMILY).referenceName(referenceName).build());
  }

  private List<Invitation> invitations(int count) {
    List<Invitation> result = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      result.add(invitation("Invitación " + i));
    }
    return result;
  }
}
