package ma.femme.controller;

import java.util.UUID;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import ma.femme.dto.GuestGiftRegistryDTO;
import ma.femme.dto.SelectGiftRequest;
import ma.femme.service.GiftRegistryService;

// Mesa de regalos del invitado. Como el resto de /rsvp, es pública: el token
// de la URL es la credencial y define sobre qué invitación se opera (nunca se
// recibe un id de invitación en el cuerpo).
@RestController
@RequestMapping("/rsvp/{token}/gifts")
@RequiredArgsConstructor
public class GiftRegistryController {

  private final GiftRegistryService giftRegistryService;

  @GetMapping
  public GuestGiftRegistryDTO get(@PathVariable UUID token) {
    return giftRegistryService.getRegistry(token);
  }

  // Elegir o cambiar el regalo. PUT: repetirlo con el mismo regalo no cambia
  // nada. 409 si el regalo se agotó mientras el invitado decidía.
  @PutMapping("/selection")
  public GuestGiftRegistryDTO select(
      @PathVariable UUID token,
      @Valid @RequestBody SelectGiftRequest request) {
    return giftRegistryService.select(token, request.giftId());
  }

  // Desistir del regalo elegido (queda disponible para las demás).
  @DeleteMapping("/selection")
  public GuestGiftRegistryDTO release(@PathVariable UUID token) {
    return giftRegistryService.release(token);
  }
}
