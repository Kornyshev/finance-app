package com.financeapp.portfolio.repository;

import com.financeapp.portfolio.entity.Instrument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface InstrumentRepository extends JpaRepository<Instrument, Long> {

    Optional<Instrument> findByTicker(String ticker);
}
