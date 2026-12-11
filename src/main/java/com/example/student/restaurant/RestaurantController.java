package com.example.student.restaurant;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.example.student.model.Role;
import com.example.student.model.User;
import com.example.student.repository.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class RestaurantController {
    private final RestaurantService service;
    private final UserRepository users;
    private final PasswordEncoder passwords;

    public record Status(String status) {}
    public record Registration(@Email @NotBlank @Size(max=255) String email,
                               @NotBlank @Size(min=8,max=72) String password) {}

    @PostMapping("/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    public void register(@Valid @RequestBody Registration value) {
        if (value.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Пароль должен занимать не больше 72 байт");
        }
        User user = new User();
        user.setEmail(value.email().strip().toLowerCase(Locale.ROOT));
        user.setPassword(passwords.encode(value.password()));
        user.setRoles(Set.of(Role.VISITOR));
        users.saveAndFlush(user);
    }

    @GetMapping("/restaurants")
    public List<Map<String,Object>> restaurants() { return service.restaurants(); }

    @PostMapping("/restaurants")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public void createRestaurant(@RequestBody RestaurantService.Restaurant value) { service.saveRestaurant(null,value); }

    @PutMapping("/restaurants/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public void updateRestaurant(@PathVariable long id, @RequestBody RestaurantService.Restaurant value) {
        service.saveRestaurant(id,value);
    }

    @DeleteMapping("/restaurants/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public void deleteRestaurant(@PathVariable long id) { service.delete("restaurants",id); }

    @GetMapping("/dishes")
    public List<Map<String,Object>> dishes(@RequestParam(defaultValue="") String search,
                                           @RequestParam(defaultValue="") String category,
                                           @RequestParam(required=false) BigDecimal max,
                                           @RequestParam(defaultValue="name") String sort) {
        return service.dishes(search.strip(),category.strip(),max,sort);
    }

    @PostMapping("/dishes")
    @PreAuthorize("hasRole('MANAGER')")
    public void createDish(@RequestBody RestaurantService.Dish value) { service.saveDish(null,value); }

    @PutMapping("/dishes/{id}")
    @PreAuthorize("hasRole('MANAGER')")
    public void updateDish(@PathVariable long id, @RequestBody RestaurantService.Dish value) {
        service.saveDish(id,value);
    }

    @DeleteMapping("/dishes/{id}")
    @PreAuthorize("hasRole('MANAGER')")
    public void deleteDish(@PathVariable long id) { service.delete("dishes",id); }

    @GetMapping("/tables")
    public List<Map<String,Object>> tables() { return service.tables(); }

    @PostMapping("/tables")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','MANAGER')")
    public void createTable(@RequestBody RestaurantService.Table value) { service.saveTable(null,value); }

    @PutMapping("/tables/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','MANAGER')")
    public void updateTable(@PathVariable long id, @RequestBody RestaurantService.Table value) {
        service.saveTable(id,value);
    }

    @DeleteMapping("/tables/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','MANAGER')")
    public void deleteTable(@PathVariable long id) { service.delete("tables",id); }

    @GetMapping("/products")
    @PreAuthorize("hasAnyRole('STOCKKEEPER','MANAGER')")
    public List<Map<String,Object>> products() { return service.products(); }

    @PostMapping("/products")
    @PreAuthorize("hasRole('STOCKKEEPER')")
    public void createProduct(@RequestBody RestaurantService.Product value) { service.saveProduct(null,value); }

    @PutMapping("/products/{id}")
    @PreAuthorize("hasRole('STOCKKEEPER')")
    public void updateProduct(@PathVariable long id, @RequestBody RestaurantService.Product value) {
        service.saveProduct(id,value);
    }

    @DeleteMapping("/products/{id}")
    @PreAuthorize("hasRole('STOCKKEEPER')")
    public void deleteProduct(@PathVariable long id) { service.delete("products",id); }

    @GetMapping("/orders")
    @PreAuthorize("hasAnyRole('VISITOR','MANAGER','WAITER')")
    public List<Map<String,Object>> orders(Authentication user) {
        return service.orders(user.getName(), staff(user,"MANAGER","WAITER"));
    }

    @GetMapping("/orders/{id}/items")
    @PreAuthorize("hasAnyRole('VISITOR','MANAGER','WAITER')")
    public List<Map<String,Object>> items(@PathVariable long id, Authentication user) {
        return service.items(id,user.getName(),staff(user,"MANAGER","WAITER"));
    }

    @PostMapping("/orders")
    @PreAuthorize("hasRole('VISITOR')")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Long> order(@RequestBody RestaurantService.Order request, Authentication user) {
        return Map.of("id",service.order(user.getName(),request));
    }

    @PatchMapping("/orders/{id}")
    @PreAuthorize("hasAnyRole('MANAGER','WAITER')")
    public void orderStatus(@PathVariable long id, @RequestBody Status value) { service.orderStatus(id,value.status()); }

    @GetMapping("/reservations")
    @PreAuthorize("hasAnyRole('VISITOR','MANAGER')")
    public List<Map<String,Object>> bookings(Authentication user) {
        return service.bookings(user.getName(),staff(user,"MANAGER"));
    }

    @PostMapping("/reservations")
    @PreAuthorize("hasRole('VISITOR')")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Long> book(@RequestBody RestaurantService.Booking request, Authentication user) {
        return Map.of("id",service.book(user.getName(),request));
    }

    @PatchMapping("/reservations/{id}")
    @PreAuthorize("hasRole('MANAGER')")
    public void bookingStatus(@PathVariable long id, @RequestBody Status value) {
        service.bookingStatus(id,value.status());
    }

    @GetMapping("/stats")
    @PreAuthorize("hasAnyRole('MANAGER','SUPER_ADMIN')")
    public Map<String,Object> stats() { return service.stats(); }

    @ExceptionHandler(DataIntegrityViolationException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public Map<String,String> integrity(DataIntegrityViolationException error) {
        return Map.of("message",error instanceof DuplicateKeyException
                ? "Такая запись уже существует"
                : "Запись дублируется, связана с другими данными или содержит недопустимое значение");
    }

    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    public org.springframework.http.ResponseEntity<Map<String,String>> input(
            org.springframework.web.server.ResponseStatusException error) {
        return org.springframework.http.ResponseEntity.status(error.getStatusCode())
                .body(Map.of("message",error.getReason()));
    }

    private static boolean staff(Authentication user, String... roles) {
        return java.util.Arrays.stream(roles).anyMatch(role -> user.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_" + role)));
    }
}
