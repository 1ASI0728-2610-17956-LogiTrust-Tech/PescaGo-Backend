package pe.upc.pescagobackend.shared.application;

import org.junit.jupiter.api.Test;
import pe.upc.pescagobackend.shared.domain.model.enums.Role;

import static org.assertj.core.api.Assertions.assertThat;

class RoleCompatibilityMapperTest {

    @Test
    void mapsLegacyRoleStrings() {
        assertThat(RoleCompatibilityMapper.toCanonicalRole("carrier")).isEqualTo(Role.CARRIER);
        assertThat(RoleCompatibilityMapper.toCanonicalRole("entrepreneur")).isEqualTo(Role.ENTREPRENEUR);
        assertThat(RoleCompatibilityMapper.toCanonicalRole("admin")).isEqualTo(Role.ADMIN);
        assertThat(RoleCompatibilityMapper.toCanonicalRole(" Reviewer ")).isEqualTo(Role.REVIEWER);
        assertThat(RoleCompatibilityMapper.toCanonicalRole("USER")).isEqualTo(Role.LEGACY_USER);
        assertThat(RoleCompatibilityMapper.toCanonicalRole(null)).isEqualTo(Role.LEGACY_USER);
    }
}
