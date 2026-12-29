package openmsme.consign.domain;

/**
 * One product you consign.
 *
 * @param srp      suggested retail price per piece in centavos, pre-filled into each sale
 * @param unitCost your cost per piece in centavos, or null when not known (margins then are not computed)
 */
public record Sku(String id, String code, String name, long srp, Long unitCost) {
}
