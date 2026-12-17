package no.nav.pleiepengerbarn.uttak.server

import no.nav.pleiepengerbarn.uttak.kontrakter.*

internal object UttaksplanForVisningMapper {
    fun berik(uttaksplan: Uttaksplan, arbeidPrBehandling: Map<BehandlingUUID, List<Arbeid>>): Uttaksplan {
        val perioder = uttaksplan.perioder.flatMap { (periode, info) ->
            // Bruk periodens kildebehandling og behold eksisterende grader, inkludert historiske spesialtilfeller.
            val arbeid = arbeidPrBehandling.getValue(info.kildeBehandlingUUID).filter { aktivitet ->
                info.utbetalingsgrader.none { it.arbeidsforhold == aktivitet.arbeidsforhold }
            }
            // Del ved start og dagen etter slutt, slik at visningsaktiviteten bare tas med innenfor arbeidsperioden.
            val knekkpunkter = sortedSetOf(periode.fom)
            arbeid.forEach { aktivitet ->
                aktivitet.perioder.forEach { (arbeidsperiode, arbeidstid) ->
                    if (arbeidstid.jobberNormalt.isZero && arbeidsperiode.fom <= periode.tom && arbeidsperiode.tom >= periode.fom) {
                        if (arbeidsperiode.fom > periode.fom) knekkpunkter.add(arbeidsperiode.fom)
                        if (arbeidsperiode.tom < periode.tom) knekkpunkter.add(arbeidsperiode.tom.plusDays(1))
                    }
                }
            }
            val starter = knekkpunkter.toList()
            starter.mapIndexed { index, fom ->
                val tom = starter.getOrNull(index + 1)?.minusDays(1) ?: periode.tom
                val grader = info.utbetalingsgrader.toMutableList()
                arbeid.forEach { aktivitet ->
                    aktivitet.perioder.forEach { (arbeidsperiode, arbeidstid) ->
                        if (arbeidstid.jobberNormalt.isZero && arbeidsperiode.fom <= fom && arbeidsperiode.tom >= tom
                            && grader.none { it.arbeidsforhold == aktivitet.arbeidsforhold }) {
                            // Vis aktiviteten med grad 0 uten at den endrer det beregnede uttaksresultatet.
                            grader.add(Utbetalingsgrader(aktivitet.arbeidsforhold, arbeidstid.jobberNormalt,
                                arbeidstid.jobberNå, Prosent.ZERO, arbeidstid.tilkommet))
                        }
                    }
                }
                LukketPeriode(fom, tom) to info.copy(utbetalingsgrader = grader)
            }
        }.toMap()
        return uttaksplan.copy(perioder = perioder)
    }
}
