package ma.femme.exception;

// El regalo ya no tiene unidades libres (otra invitación tomó la última).
public class GiftUnavailableException extends RuntimeException {

  public GiftUnavailableException(String giftName) {
    super("Lo sentimos, «" + giftName + "» ya no está disponible. Elige otro regalo.");
  }
}
