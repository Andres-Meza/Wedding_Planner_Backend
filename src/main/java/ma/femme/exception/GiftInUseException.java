package ma.femme.exception;

public class GiftInUseException extends RuntimeException {

  public GiftInUseException(String giftName, long selections) {
    super("No puedes eliminar «" + giftName + "» porque ya lo eligieron " + selections
        + (selections == 1 ? " invitación." : " invitaciones."));
  }
}
