package openmsme.consign.domain;

/**
 * A store holding your goods on consignment.
 *
 * @param commissionBp the outlet's commission, in hundredths of a percent, from YOUR agreement with it.
 *                     The tool has no default: Go Lokal! and OTOP hub terms were not checked.
 */
public record Outlet(String id, String name, Kind kind, int commissionBp, String notes) {

    public enum Kind {
        GO_LOKAL("DTI Go Lokal! store"),
        OTOP_HUB("OTOP hub"),
        OTHER("Other consignment outlet");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public static Kind parse(String s) {
            try {
                return Kind.valueOf(s == null ? "" : s.trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("unknown outlet kind '" + s + "'");
            }
        }
    }
}
