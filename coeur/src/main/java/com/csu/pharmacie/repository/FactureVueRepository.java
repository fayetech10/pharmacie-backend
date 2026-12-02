package com.csu.pharmacie.repository;

import com.csu.pharmacie.entity.FactureVue;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface FactureVueRepository extends JpaRepository<FactureVue, String> {
    List<FactureVue> findByUserId(String userId);
}
