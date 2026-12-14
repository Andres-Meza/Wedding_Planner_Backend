package ma.femme.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import ma.femme.dto.AdminGiftDTO;
import ma.femme.dto.AdminGiftOverviewDTO;
import ma.femme.dto.GiftImportResultDTO;
import ma.femme.dto.SaveGiftRequest;
import ma.femme.service.AdminGiftService;

// Solo ADMIN (regla /admin/** de SecurityConfig). Es el único lugar donde se
// ve quién eligió cada regalo.
@RestController
@RequestMapping("/admin/gifts")
@RequiredArgsConstructor
public class AdminGiftController {

  private final AdminGiftService adminGiftService;

  @GetMapping
  public AdminGiftOverviewDTO overview() {
    return adminGiftService.overview();
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public AdminGiftDTO create(@Valid @RequestBody SaveGiftRequest request) {
    return adminGiftService.create(request);
  }

  @PutMapping("/{id}")
  public AdminGiftDTO update(@PathVariable Long id, @Valid @RequestBody SaveGiftRequest request) {
    return adminGiftService.update(id, request);
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(@PathVariable Long id) {
    adminGiftService.delete(id);
  }

  @PostMapping(path = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public GiftImportResultDTO importFile(@RequestParam("file") MultipartFile file) {
    return adminGiftService.importFile(file);
  }
}
