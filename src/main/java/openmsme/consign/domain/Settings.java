package openmsme.consign.domain;

/**
 * The maker's own details that change how results are read.
 *
 * @param vat            whether the maker is VAT-registered; UNSET is treated like VAT-registered for warnings
 * @param size           taxpayer size by yearly gross sales (RA 11976), stored as the maker states it
 * @param deemedSaleDays days after delivery after which unsold consigned goods count as sold for VAT
 *                       (Tax Code Sec. 106(B)(3): 60)
 * @param warnBeforeDays how many days before that the tool starts warning (this tool's own default: 15)
 */
public record Settings(String makerName, Vat vat, Size size, int deemedSaleDays, int warnBeforeDays) {

    public static Settings defaults() {
        return new Settings("", Vat.UNSET, Size.UNSET, Rules.DEEMED_SALE_DAYS, Rules.DEFAULT_WARN_BEFORE_DAYS);
    }

    public Settings {
        if (deemedSaleDays < 1 || deemedSaleDays > 3650) {
            throw new IllegalArgumentException("the deemed-sale period must be 1 to 3650 days");
        }
        if (warnBeforeDays < 0 || warnBeforeDays >= deemedSaleDays) {
            throw new IllegalArgumentException("start warning 0 to " + (deemedSaleDays - 1) + " days before the deemed-sale day");
        }
    }

    public enum Vat {
        VAT("VAT-registered"), NON_VAT("Not VAT-registered"), UNSET("Not set");

        private final String label;

        Vat(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public static Vat parse(String s) {
            try {
                return Vat.valueOf(s == null ? "" : s.trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("unknown VAT status '" + s + "'");
            }
        }
    }

    public enum Size {
        MICRO("Micro (below PHP 3M)"), SMALL("Small (PHP 3M to below 20M)"), MEDIUM("Medium (PHP 20M to below 1B)"),
        LARGE("Large (PHP 1B and up)"), UNSET("Not set");

        private final String label;

        Size(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public static Size parse(String s) {
            try {
                return Size.valueOf(s == null ? "" : s.trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("unknown taxpayer size '" + s + "'");
            }
        }
    }
}
