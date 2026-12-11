package com.pms.iam;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class RoleQuery {

    private final JdbcTemplate jdbc;

    RoleQuery(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<RoleResponse> roles() {
        return jdbc.query("""
                select r.id, r.code, r.name,
                       coalesce(array_agg(rp.permission_code order by rp.permission_code) filter (where rp.permission_code is not null), '{}') as permissions
                  from iam.role r left join iam.role_permission rp on rp.role_id = r.id
                 group by r.id, r.code, r.name order by r.code""",
                (rs, i) -> new RoleResponse(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"),
                        List.of((String[]) rs.getArray("permissions").getArray())));
    }
}
