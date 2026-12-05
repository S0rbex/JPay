package ukma.jpay.security;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public class UserForm {

    @NotBlank
    private String username;

    @NotNull(message = "Choose a role")
    private Role role = Role.ROLE_OPERATOR;

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public Role getRole() {
        return role;
    }

    public void setRole(Role role) {
        this.role = role;
    }
}
