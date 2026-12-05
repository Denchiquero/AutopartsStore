package ru.mirea.autopartsstore.fitment.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.mirea.autopartsstore.fitment.entity.PartFitment;
import ru.mirea.autopartsstore.fitment.entity.VehicleApplication;

import java.util.List;
import java.util.Optional;

public interface PartFitmentRepository
        extends JpaRepository<PartFitment, Long> {

    boolean existsByPart_IdAndVehicleApplication_Id(
            Long partId,
            Long vehicleApplicationId
    );

    Optional<PartFitment> findByPart_IdAndVehicleApplication_Id(
            Long partId,
            Long vehicleApplicationId
    );

    List<PartFitment> findByPart_Id(Long partId);

    /** Only vehicles tied to sellable parts in our PostgreSQL catalogue. */
    @Query("""
        SELECT DISTINCT pf.vehicleApplication FROM PartFitment pf
        WHERE pf.vehicleApplication.fapiModificationId IS NOT NULL
        """)
    List<VehicleApplication> findStoreVehicleApplications();

    @Query("""
        SELECT DISTINCT pf.vehicleApplication.fapiModificationId FROM PartFitment pf
        WHERE pf.vehicleApplication.fapiModificationId IS NOT NULL
        """)
    List<Long> findAvailableFapiModificationIds();

    @Query("""
        SELECT pf FROM PartFitment pf
        JOIN FETCH pf.part p
        JOIN FETCH p.manufacturer
        JOIN FETCH p.category
        WHERE pf.vehicleApplication.fapiModificationId = :modificationId
        """)
    List<PartFitment> findStorePartsForFapiModification(
            @Param("modificationId") Long modificationId
    );

    @Query("""
        SELECT pf
        FROM PartFitment pf
        JOIN FETCH pf.part p
        JOIN FETCH p.manufacturer
        JOIN FETCH p.category
        WHERE pf.vehicleApplication.id = :vehicleId
        """)
    List<PartFitment> findByVehicleApplication_Id(
            @Param("vehicleId") Long vehicleId
    );
}