package ma.femme.exception;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

  @ExceptionHandler(InvitationNotFoundException.class)
  public ResponseEntity<Map<String, Object>> handleInvitationNotFound(
      InvitationNotFoundException ex) {
    return buildResponse(HttpStatus.NOT_FOUND, ex.getMessage());
  }

  // Token de la invitación divertida inexistente (404, sin repetir el token).
  @ExceptionHandler(FunInvitationNotFoundException.class)
  public ResponseEntity<Map<String, Object>> handleFunInvitationNotFound(
      FunInvitationNotFoundException ex) {
    return buildResponse(HttpStatus.NOT_FOUND, ex.getMessage());
  }

  @ExceptionHandler(GuestNotFoundException.class)
  public ResponseEntity<Map<String, Object>> handleGuestNotFound(GuestNotFoundException ex) {
    return buildResponse(HttpStatus.NOT_FOUND, ex.getMessage());
  }

  // Cambiar respuestas de un cuestionario ya completado.
  @ExceptionHandler(FunQuizCompletedException.class)
  public ResponseEntity<Map<String, Object>> handleFunQuizCompleted(FunQuizCompletedException ex) {
    return buildResponse(HttpStatus.CONFLICT, ex.getMessage());
  }

  // Borrar un menú que ya eligieron invitados.
  @ExceptionHandler(MenuInUseException.class)
  public ResponseEntity<Map<String, Object>> handleMenuInUse(MenuInUseException ex) {
    return buildResponse(HttpStatus.CONFLICT, ex.getMessage());
  }

  // El menú por defecto (Menú 1 / Menú Infantil 1) no existe o está inactivo.
  @ExceptionHandler(DefaultMenuUnavailableException.class)
  public ResponseEntity<Map<String, Object>> handleDefaultMenuUnavailable(
      DefaultMenuUnavailableException ex) {
    return buildResponse(HttpStatus.CONFLICT, ex.getMessage());
  }

  // --- Mesa de regalos ---

  @ExceptionHandler(GiftNotFoundException.class)
  public ResponseEntity<Map<String, Object>> handleGiftNotFound(GiftNotFoundException ex) {
    return buildResponse(HttpStatus.NOT_FOUND, ex.getMessage());
  }

  // Otra invitación tomó la última unidad: el invitado debe elegir otro.
  @ExceptionHandler(GiftUnavailableException.class)
  public ResponseEntity<Map<String, Object>> handleGiftUnavailable(GiftUnavailableException ex) {
    return buildResponse(HttpStatus.CONFLICT, ex.getMessage());
  }

  @ExceptionHandler(GiftInUseException.class)
  public ResponseEntity<Map<String, Object>> handleGiftInUse(GiftInUseException ex) {
    return buildResponse(HttpStatus.CONFLICT, ex.getMessage());
  }

  // Archivo inválido: además del mensaje, la lista de errores por fila.
  @ExceptionHandler(GiftImportException.class)
  public ResponseEntity<Map<String, Object>> handleGiftImport(GiftImportException ex) {
    return buildResponse(HttpStatus.BAD_REQUEST, ex.getMessage(), Map.of("errors", ex.getErrors()));
  }

  @ExceptionHandler(MaxUploadSizeExceededException.class)
  public ResponseEntity<Map<String, Object>> handleMaxUploadSize(
      MaxUploadSizeExceededException ex) {
    return buildResponse(
        HttpStatus.CONTENT_TOO_LARGE, "El archivo supera el tamaño máximo de 1 MB.");
  }

  @ExceptionHandler({ MissingServletRequestPartException.class, MultipartException.class })
  public ResponseEntity<Map<String, Object>> handleMultipart(Exception ex) {
    return buildResponse(HttpStatus.BAD_REQUEST, "Selecciona un archivo para importar.");
  }

  // Cuerpo JSON ilegible o con tipos incorrectos (ej. giftId = "abc").
  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<Map<String, Object>> handleUnreadable(HttpMessageNotReadableException ex) {
    return buildResponse(HttpStatus.BAD_REQUEST, "Invalid request body");
  }

  @ExceptionHandler(IllegalArgumentException.class)
  public ResponseEntity<Map<String, Object>> handleInvalidArgument(
      IllegalArgumentException ex) {
    return buildResponse(HttpStatus.BAD_REQUEST, ex.getMessage());
  }

  // Se dispara, por ejemplo, al borrar una mesa que todavía tiene
  // invitados asignados (la FK tiene ON DELETE RESTRICT).
  @ExceptionHandler(DataIntegrityViolationException.class)
  public ResponseEntity<Map<String, Object>> handleDataIntegrityViolation(
      DataIntegrityViolationException ex) {
    return buildResponse(
        HttpStatus.CONFLICT,
        "This action violates a data integrity constraint — check for related records "
            + "(e.g. a table still has guests assigned) before trying again.");
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<Map<String, Object>> handleValidation(
      MethodArgumentNotValidException ex) {

    String detail = ex.getBindingResult().getFieldErrors().stream()
        .map(error -> error.getField() + ": " + error.getDefaultMessage())
        .reduce((a, b) -> a + "; " + b)
        .orElse("Invalid data");

    return buildResponse(HttpStatus.BAD_REQUEST, detail);
  }

  private ResponseEntity<Map<String, Object>> buildResponse(
      HttpStatus status,
      String message) {

    return buildResponse(status, message, Map.of());
  }

  private ResponseEntity<Map<String, Object>> buildResponse(
      HttpStatus status,
      String message,
      Map<String, Object> extra) {

    Map<String, Object> body = new LinkedHashMap<>();
    body.put("timestamp", LocalDateTime.now().toString());
    body.put("status", status.value());
    body.put("message", message);
    body.putAll(extra);

    return ResponseEntity.status(status).body(body);
  }
}
