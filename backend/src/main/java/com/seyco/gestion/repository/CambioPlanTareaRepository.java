package com.seyco.gestion.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.seyco.gestion.entity.CambioPlanTarea;

public interface CambioPlanTareaRepository extends JpaRepository<CambioPlanTarea, Long> {

	List<CambioPlanTarea> findByProyectoIdOrderByFechaHoraDescIdDesc(Long proyectoId);
}
