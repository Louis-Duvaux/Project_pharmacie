package pharmacie.dao;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import pharmacie.entity.Fournisseur;

public interface FournisseurRepository extends JpaRepository<Fournisseur, Integer> {

    /**
     * Trouve tous les fournisseurs qui fournissent au moins une des catégories données.
     * 
     * @param categoryCodes les codes des catégories
     * @return la liste des fournisseurs concernés
     */
    @Query("SELECT DISTINCT f FROM Fournisseur f JOIN FETCH f.categories c WHERE c.code IN :categoryCodes")
    List<Fournisseur> findByCategoryCodes(List<Integer> categoryCodes);

    Fournisseur findByNom(String nom);
}
