package com.csu.pharmacie.cartes.depot;

import com.csu.pharmacie.entity.User;
import com.csu.pharmacie.entity.Role;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Comptes de la plateforme (table {@code users}), partagés avec service-identite. */
public interface DepotCompte extends JpaRepository<User, String> {

    boolean existsByUsernameIgnoreCase(String username);

    boolean existsByEmailIgnoreCase(String email);

    List<User> findByRoleIn(Collection<Role> roles);
}
