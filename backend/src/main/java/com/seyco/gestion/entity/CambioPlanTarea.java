package com.seyco.gestion.entity;

import java.time.LocalDate;
import java.time.LocalDateTime;

import com.fasterxml.jackson.annotation.JsonIgnore;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

// Historial del plan: un registro cada vez que se cambian las fechas plan de una tarea con la
// línea base ya fijada (sólo se puede en tareas que todavía no empezaron). Lo genera
// TareaService al guardar, sin que el usuario haga nada extra. Guarda id, número y nombre de la
// tarea como valores (sin clave foránea): el registro queda aunque la tarea se borre.
@Entity
@Table(name = "cambio_plan_tarea")
public class CambioPlanTarea {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@JsonIgnore
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "proyecto_id", nullable = false)
	private Proyecto proyecto;

	@Column(name = "tarea_id", nullable = false)
	private Long tareaId;

	@Column(length = 20)
	private String numero;

	@Column(nullable = false, length = 150)
	private String nombre;

	@Column(name = "inicio_antes")
	private LocalDate inicioAntes;

	@Column(name = "fin_antes")
	private LocalDate finAntes;

	@Column(name = "inicio_nuevo")
	private LocalDate inicioNuevo;

	@Column(name = "fin_nuevo")
	private LocalDate finNuevo;

	@Column(name = "fecha_hora", nullable = false)
	private LocalDateTime fechaHora;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "usuario_id")
	private Usuario usuario;

	public Long getId() {
		return id;
	}

	public Proyecto getProyecto() {
		return proyecto;
	}

	public void setProyecto(Proyecto proyecto) {
		this.proyecto = proyecto;
	}

	public Long getTareaId() {
		return tareaId;
	}

	public void setTareaId(Long tareaId) {
		this.tareaId = tareaId;
	}

	public String getNumero() {
		return numero;
	}

	public void setNumero(String numero) {
		this.numero = numero;
	}

	public String getNombre() {
		return nombre;
	}

	public void setNombre(String nombre) {
		this.nombre = nombre;
	}

	public LocalDate getInicioAntes() {
		return inicioAntes;
	}

	public void setInicioAntes(LocalDate inicioAntes) {
		this.inicioAntes = inicioAntes;
	}

	public LocalDate getFinAntes() {
		return finAntes;
	}

	public void setFinAntes(LocalDate finAntes) {
		this.finAntes = finAntes;
	}

	public LocalDate getInicioNuevo() {
		return inicioNuevo;
	}

	public void setInicioNuevo(LocalDate inicioNuevo) {
		this.inicioNuevo = inicioNuevo;
	}

	public LocalDate getFinNuevo() {
		return finNuevo;
	}

	public void setFinNuevo(LocalDate finNuevo) {
		this.finNuevo = finNuevo;
	}

	public LocalDateTime getFechaHora() {
		return fechaHora;
	}

	public void setFechaHora(LocalDateTime fechaHora) {
		this.fechaHora = fechaHora;
	}

	public Usuario getUsuario() {
		return usuario;
	}

	public void setUsuario(Usuario usuario) {
		this.usuario = usuario;
	}
}
