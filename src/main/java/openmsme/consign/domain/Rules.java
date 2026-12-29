package openmsme.consign.domain;

/**
 * Every rule, figure and printed legal wording the tool relies on, in one place,
 * each with where it comes from. Checked on 22 and 29 December 2026; see the
 * README's rules table. A figure here that the user may need to change is also
 * a setting in the data file.
 */
public final class Rules {

    private Rules() {
    }

    /** Tax Code Sec. 106(B)(3) (RA 8424): consigned goods not sold within 60 days from consignment are deemed sold (VAT). */
    public static final int DEEMED_SALE_DAYS = 60;
    public static final String DEEMED_SALE_SOURCE =
            "Tax Code Sec. 106(B)(3), RA 8424 (1997 text read; no later change found, consolidated copy not read): "
            + "goods consigned and not sold within 60 days from the date consigned are deemed sold, for a VAT-registered seller.";

    /** This tool's own choice, not a rule: start warning 15 days before the deemed-sale day. */
    public static final int DEFAULT_WARN_BEFORE_DAYS = 15;

    /** RA 11976 (Ease of Paying Taxes Act): the Invoice is the sales document; an Official Receipt no longer supports a sale. */
    public static final String NOT_AN_INVOICE =
            "This is a consignment settlement statement between the consignor and the outlet. It is not an Invoice, not an Official"
            + " Receipt and not a BIR electronic invoice. Under RA 11976 the Invoice is the document that supports a sale; the seller"
            + " issues it from its registered invoices. Who invoices the buyer, and on what amount, depends on the consignment agreement.";

    /** RMC 112-2026: accepted label for the withholding line, shown below the total without reducing gross sales. */
    public static final String CWT_LABEL = "Less: Creditable Withholding Tax";
    public static final String CWT_NOTE = "Withholding tax the outlet kept counts as paid only if the outlet gives you BIR Form 2307"
            + " (Certificate of Creditable Tax Withheld at Source) for it. Gross sales are not reduced by it.";

    public static final String TERMS_NOTE = "Commission rates are the ones you typed from each outlet's agreement. This tool did not"
            + " check DTI Go Lokal! or OTOP hub terms.";
}
