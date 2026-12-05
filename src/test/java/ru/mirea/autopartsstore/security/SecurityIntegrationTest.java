package ru.mirea.autopartsstore.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import ru.mirea.autopartsstore.auth.entity.AppUser;
import ru.mirea.autopartsstore.auth.entity.UserRole;
import ru.mirea.autopartsstore.auth.repository.AppUserRepository;
import ru.mirea.autopartsstore.auth.service.JwtService;
import ru.mirea.autopartsstore.customer.entity.Customer;
import ru.mirea.autopartsstore.customer.repository.CustomerRepository;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>(
                    "postgres:17-alpine"
            );

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private CustomerRepository customerRepository;

    private String userToken;
    private String adminToken;

    @BeforeEach
    void setUp() {

        String suffix = UUID.randomUUID()
                .toString()
                .substring(0, 8);

        Customer customer = new Customer();
        customer.setName("Test User");
        customer.setEmail(
                "user-" + suffix + "@test.ru"
        );

        customer =
                customerRepository.save(customer);

        AppUser user = new AppUser();
        user.setEmail(customer.getEmail());
        user.setPasswordHash("test");
        user.setRole(UserRole.USER);
        user.setCustomer(customer);

        user = appUserRepository.save(user);

        userToken =
                jwtService.generateToken(user);


        AppUser admin = new AppUser();
        admin.setEmail(
                "admin-" + suffix + "@test.ru"
        );
        admin.setPasswordHash("test");
        admin.setRole(UserRole.ADMIN);

        admin = appUserRepository.save(admin);

        adminToken =
                jwtService.generateToken(admin);
    }

    @Test
    void parts_shouldBePublic() throws Exception {

        mockMvc.perform(
                        get("/api/parts")
                )
                .andExpect(
                        status().isOk()
                );
    }

    @Test
    void tokenKeepsOriginalIdentityWhenEmailIsReused() throws Exception {
        Long originalId = jwtService.extractUserId(userToken);
        AppUser original = appUserRepository.findById(originalId).orElseThrow();
        String oldEmail = original.getEmail();
        String newEmail = "changed-" + UUID.randomUUID() + "@test.ru";

        mockMvc.perform(put("/api/profile")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType("application/json")
                        .content("{\"name\":\"Updated User\",\"phone\":\"+79999999999\",\"email\":\"" + newEmail + "\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/register")
                        .contentType("application/json")
                        .content("{\"name\":\"Replacement\",\"phone\":\"+79999999998\",\"email\":\""
                                + oldEmail + "\",\"password\":\"Test-password-123\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(originalId))
                .andExpect(jsonPath("$.email").value(newEmail));
    }

    @Test
    void deletedAccountTokenCannotAuthenticateReplacement() throws Exception {
        AppUser original = appUserRepository.findById(jwtService.extractUserId(userToken)).orElseThrow();
        appUserRepository.delete(original);
        AppUser replacement = new AppUser();
        replacement.setEmail(original.getEmail());
        replacement.setPasswordHash("test");
        replacement.setRole(UserRole.USER);
        appUserRepository.save(replacement);

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void profile_shouldRequireAuthentication()
            throws Exception {

        mockMvc.perform(
                        get("/api/profile")
                )
                .andExpect(
                        status().isUnauthorized()
                )

        .andExpect(
                jsonPath("$.status")
                        .value(401)
        )
                .andExpect(
                        jsonPath("$.error")
                                .value("Unauthorized")
                )
                .andExpect(
                        jsonPath("$.message")
                                .value("Authentication required")
                )
                .andExpect(
                        jsonPath("$.path")
                                .value("/api/profile")
                );
    }

    @Test
    void inventory_shouldRejectUser()
            throws Exception {

        mockMvc.perform(
                        get("/api/inventory")
                                .header(
                                        "Authorization",
                                        "Bearer " + userToken
                                )
                )
                .andExpect(
                        status().isForbidden()
                )
                .andExpect(
                        jsonPath("$.status")
                                .value(403)
                )
                .andExpect(
                        jsonPath("$.error")
                                .value("Forbidden")
                )
                .andExpect(
                        jsonPath("$.message")
                                .value("Access denied")
                )
                .andExpect(
                        jsonPath("$.path")
                                .value("/api/inventory")
                );
    }

    @Test
    void inventory_shouldAllowAdmin()
            throws Exception {

        mockMvc.perform(
                        get("/api/inventory")
                                .header(
                                        "Authorization",
                                        "Bearer " + adminToken
                                )
                )
                .andExpect(
                        status().isOk()
                );
    }

    @Test
    void profile_shouldReturnCurrentUser()
            throws Exception {

        mockMvc.perform(
                        get("/api/profile")
                                .header(
                                        "Authorization",
                                        "Bearer " + userToken
                                )
                )
                .andExpect(
                        status().isOk()
                )
                .andExpect(
                        jsonPath("$.role")
                                .value("USER")
                )
                .andExpect(
                        jsonPath("$.customerId")
                                .exists()
                );
    }

    @Test
    void orders_shouldRequireAuthentication()
            throws Exception {

        mockMvc.perform(
                        get("/api/orders")
                )
                .andExpect(
                        status().isUnauthorized()
                );
    }

    @Test
    void orders_shouldAllowUser()
            throws Exception {

        mockMvc.perform(
                        get("/api/orders")
                                .header(
                                        "Authorization",
                                        "Bearer " + userToken
                                )
                )
                .andExpect(
                        status().isOk()
                )
                .andExpect(
                        jsonPath("$.content").isArray()
                );
    }

    @Test
    void orderStatus_shouldRejectUser()
            throws Exception {

        mockMvc.perform(
                        patch("/api/orders/999/status")
                                .header(
                                        "Authorization",
                                        "Bearer " + userToken
                                )
                                .contentType(
                                        "application/json"
                                )
                                .content("""
                            {
                              "status": "CONFIRMED"
                            }
                            """)
                )
                .andExpect(
                        status().isForbidden()
                );
    }

    @Test
    void partsCreate_shouldRejectUser()
            throws Exception {

        mockMvc.perform(
                        post("/api/parts")
                                .header(
                                        "Authorization",
                                        "Bearer " + userToken
                                )
                                .contentType(
                                        "application/json"
                                )
                                .content("""
                            {
                              "name": "Test part",
                              "sku": "TEST",
                              "article": "TEST",
                              "description": "Test",
                              "price": 500,
                              "manufacturerId": 1,
                              "categoryId": 1
                            }
                            """)
                )
                .andExpect(
                        status().isForbidden()
                );
    }
}
