package br.com.gestaofrota.poc;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface RegistroRepository extends JpaRepository<Registro, UUID> {}
