package lk.coopfed.knoweb.m1party.internal.security.seed;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * SEC-04: Proves that all required production role templates exist in {@code role-templates.yaml}
 * with trilingual descriptions (en, si, ta), valid permission codes, and proper scope hygiene.
 */
class RoleTemplatesSeedTest {

    private static final List<String> REQUIRED_TEMPLATES = List.of(
            "MPCS Accountant",
            "MPCS GM or Chairman",
            "Federation Procurement Officer",
            "Marketing and Accounts",
            "Entity Auditor",
            "Federation Auditor",
            "NOC Operator",
            "Helpdesk");

    @Test
    @SuppressWarnings("unchecked")
    void allRequiredRoleTemplatesExistWithTrilingualNamesAndValidPermissions() {
        Yaml yaml = new Yaml();
        Map<String, Object> permDoc;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("seed/m1party/permissions.yaml")) {
            assertThat(in).isNotNull();
            permDoc = yaml.load(in);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        List<Map<String, Object>> permList = (List<Map<String, Object>>) permDoc.get("permissions");
        Set<String> validCodes =
                permList.stream().map(p -> (String) p.get("code")).collect(Collectors.toSet());

        Map<String, Object> tmplDoc;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("seed/m1party/role-templates.yaml")) {
            assertThat(in).isNotNull();
            tmplDoc = yaml.load(in);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        List<Map<String, Object>> templates = (List<Map<String, Object>>) tmplDoc.get("templates");
        Map<String, Map<String, Object>> byName =
                templates.stream().collect(Collectors.toMap(t -> (String) t.get("name_en"), t -> t));

        for (String required : REQUIRED_TEMPLATES) {
            Map<String, Object> tmpl = byName.get(required);
            assertThat(tmpl).as("Missing role template: %s", required).isNotNull();
            assertThat((String) tmpl.get("name_si")).isNotBlank().doesNotContain("\uFFFD");
            assertThat((String) tmpl.get("name_ta")).isNotBlank().doesNotContain("\uFFFD");

            List<String> perms = (List<String>) tmpl.get("permissions");
            assertThat(perms).isNotEmpty();
            for (String code : perms) {
                assertThat(code).doesNotStartWith("hello.");
                assertThat(validCodes)
                        .as("Template %s references unknown permission %s", required, code)
                        .contains(code);
            }
        }

        assertThat(byName.get("Federation Auditor").get("role_class")).isEqualTo("FEDERATION_VIEW");
        assertThat(byName.get("Entity Auditor").get("role_class")).isEqualTo("OWN");
    }
}
