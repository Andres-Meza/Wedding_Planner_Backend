package ma.femme.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

// El invitado solo envía QUÉ regalo quiere: la invitación sale del token de
// la URL, nunca del cuerpo, para que no pueda operar sobre otra invitación.
public record SelectGiftRequest(@NotNull @Positive Long giftId) {
}
