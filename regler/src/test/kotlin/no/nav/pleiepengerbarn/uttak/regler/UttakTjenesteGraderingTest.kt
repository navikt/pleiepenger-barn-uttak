package no.nav.pleiepengerbarn.uttak.regler

import no.nav.pleiepengerbarn.uttak.kontrakter.*
import no.nav.pleiepengerbarn.uttak.regler.UttaksperiodeAsserts.sjekkIkkeOppfylt
import no.nav.pleiepengerbarn.uttak.regler.UttaksperiodeAsserts.sjekkOppfylt
import no.nav.pleiepengerbarn.uttak.regler.domene.RegelGrunnlag
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.math.BigDecimal
import java.time.Duration
import java.time.LocalDate
import java.time.Month
import java.util.*

internal class UttakTjenesteGraderingTest {

    private companion object {
        private val INGENTING = Duration.ZERO

        private val arbeidsforhold1 = UUID.randomUUID().toString()
        private val arbeidsforhold2 = UUID.randomUUID().toString()
        private val arbeidsforhold3 = UUID.randomUUID().toString()

        private const val aktørIdSøker = "123"
        private const val aktørIdBarn = "456"
    }

    private val helePerioden =
        LukketPeriode(LocalDate.of(2020, Month.JANUARY, 1), LocalDate.of(2020, Month.JANUARY, 31))
    private val helePeriodenSøktUttak = SøktUttak(helePerioden)

    @ParameterizedTest
    @CsvSource("AT, false", "AT, true", "BA, false", "BA, true")
    internal fun `Aktivitet med normalarbeidstid 0 kan ikke overstyres`(arbeidstype: String, nyeRegler: Boolean) {
        val periode = LukketPeriode("2020-01-06/2020-01-10")
        val aktivitet = Arbeidsforhold(type = arbeidstype)
        val behandlingUUID = nesteBehandlingUUID()
        val grunnlag = RegelGrunnlag(
            saksnummer = nesteSaksnummer(),
            søker = Søker(aktørIdSøker),
            barn = Barn(aktørIdBarn),
            pleiebehov = mapOf(periode to Pleiebehov.PROSENT_100),
            søktUttak = listOf(SøktUttak(periode)),
            arbeid = listOf(Arbeid(aktivitet, mapOf(periode to ArbeidsforholdPeriodeInfo(Duration.ZERO, Duration.ZERO)))),
            behandlingUUID = behandlingUUID,
            virkningstidspunktForRegelPrBehandling = if (nyeRegler) mapOf(
                behandlingUUID to VirkningstidspunktForRegler(mapOf(RegelSett.NY_ELLER_BORTFALT_AKTIVITET to periode.fom))
            ) else emptyMap(),
            overstyrtInput = mapOf(
                periode to OverstyrtInput(HUNDRE_PROSENT, null, listOf(OverstyrtUtbetalingsgradPerArbeidsforhold(Prosent(50), aktivitet)))
            )
        )

        assertThatThrownBy { UttakTjeneste.uttaksplan(grunnlag) }
            .isInstanceOf(ValideringException::class.java)
            .hasMessageContaining("normalarbeidstid 0")
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    internal fun `Arbeidsforhold og aktiviteter med normalarbeidstid 0 utelates uten å påvirke andre grader`(nyeRegler: Boolean) {
        val periode = LukketPeriode("2020-01-06/2020-01-10")
        val vanligArbeid = Arbeidsforhold(type = "AT", arbeidsforholdId = arbeidsforhold1)
        val arbeidMed0Normalarbeidstid = mapOf(
            Arbeidsforhold(type = "AT", arbeidsforholdId = arbeidsforhold2) to
                ArbeidsforholdPeriodeInfo(Duration.ZERO, Duration.ofHours(2), true),
            Arbeidsforhold(type = Arbeidstype.FRILANSER.kode) to
                ArbeidsforholdPeriodeInfo(Duration.ZERO, Duration.ZERO, false)
        )
        val arbeid = arbeidMed0Normalarbeidstid + (vanligArbeid to ArbeidsforholdPeriodeInfo(FULL_DAG, INGENTING))
        val behandlingUUID = nesteBehandlingUUID()
        val grunnlag = RegelGrunnlag(
            saksnummer = nesteSaksnummer(),
            søker = Søker(aktørId = aktørIdSøker),
            barn = Barn(aktørId = aktørIdBarn),
            pleiebehov = mapOf(periode to Pleiebehov.PROSENT_100),
            søktUttak = listOf(SøktUttak(periode)),
            arbeid = arbeid.map { (arbeidsforhold, info) -> Arbeid(arbeidsforhold, mapOf(periode to info)) },
            behandlingUUID = behandlingUUID,
            virkningstidspunktForRegelPrBehandling = if (nyeRegler) mapOf(
                behandlingUUID to VirkningstidspunktForRegler(mapOf(RegelSett.NY_ELLER_BORTFALT_AKTIVITET to periode.fom))
            ) else emptyMap()
        )

        val uttaksplan = UttakTjeneste.uttaksplan(grunnlag)

        assertThat(uttaksplan.perioder.keys).containsExactly(periode)
        val resultat = uttaksplan.perioder.getValue(periode)
        assertThat(resultat.uttaksgrad).isEqualByComparingTo(HUNDRE_PROSENT)
        assertThat(resultat.utbetalingsgrader.map { it.arbeidsforhold }).containsExactly(vanligArbeid)
        assertThat(resultat.utbetalingsgrader.single { it.arbeidsforhold == vanligArbeid }.utbetalingsgrad)
            .isEqualByComparingTo(HUNDRE_PROSENT)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    internal fun `Uttaksperiode returneres når eneste arbeidsforhold har 0 normalarbeidstid`(nyeRegler: Boolean) {
        val periode = LukketPeriode("2020-01-06/2020-01-10")
        val behandlingUUID = nesteBehandlingUUID()
        val grunnlag = RegelGrunnlag(
            saksnummer = nesteSaksnummer(),
            søker = Søker(aktørId = aktørIdSøker),
            barn = Barn(aktørId = aktørIdBarn),
            pleiebehov = mapOf(periode to Pleiebehov.PROSENT_100),
            søktUttak = listOf(SøktUttak(periode)),
            arbeid = mapOf(
                arbeidsforhold1 to mapOf(periode to ArbeidsforholdPeriodeInfo(Duration.ZERO, Duration.ZERO))
            ).somArbeid(),
            behandlingUUID = behandlingUUID,
            virkningstidspunktForRegelPrBehandling = if (nyeRegler) mapOf(
                behandlingUUID to VirkningstidspunktForRegler(mapOf(RegelSett.NY_ELLER_BORTFALT_AKTIVITET to periode.fom))
            ) else emptyMap()
        )

        val uttaksplan = UttakTjeneste.uttaksplan(grunnlag)

        assertThat(uttaksplan.perioder.keys).containsExactly(periode)
        val resultat = uttaksplan.perioder.getValue(periode)
        assertThat(resultat.utbetalingsgrader).isEmpty()
    }

    @Test
    internal fun `En uttaksperiode med overlappende tilsynsperiode skal føre til redusert grad på uttaksperiode`() {
        val grunnlag = RegelGrunnlag(
            saksnummer = nesteSaksnummer(),
            søker = Søker(
                aktørId = aktørIdSøker
            ),
            barn = Barn(
                aktørId = aktørIdBarn
            ),
            pleiebehov = mapOf(
                helePerioden to Pleiebehov.PROSENT_100
            ),
            søktUttak = listOf(
                helePeriodenSøktUttak
            ),
            tilsynsperioder = mapOf(
                helePerioden to Prosent(20)
            ).somTilsynperioder(),
            arbeid = mapOf(
                arbeidsforhold1 to mapOf(helePerioden to ArbeidsforholdPeriodeInfo(FULL_DAG, INGENTING))
            ).somArbeid(),
            behandlingUUID = nesteBehandlingUUID()

        )

        val uttaksplan = UttakTjeneste.uttaksplan(grunnlag)

        assertThat(uttaksplan.perioder).hasSize(5)
        sjekkOppfylt(
            uttaksplan,
            listOf(
                LukketPeriode("2020-01-01/2020-01-03"),
                LukketPeriode("2020-01-06/2020-01-10"),
                LukketPeriode("2020-01-13/2020-01-17"),
                LukketPeriode("2020-01-20/2020-01-24"),
                LukketPeriode("2020-01-27/2020-01-31")
            ),
            Prosent(80.00),
            mapOf(arbeidsforhold1 to Prosent(80.00)),
            Årsak.GRADERT_MOT_TILSYN
        )
    }

    @Test
    internal fun `En uttaksperiode med overlappende tilsynsperiode som er under 10 prosent skal ikke føre til redusert grad`() {
        val grunnlag = RegelGrunnlag(
            saksnummer = nesteSaksnummer(),
            søker = Søker(
                aktørId = aktørIdSøker
            ),
            barn = Barn(
                aktørId = aktørIdBarn
            ),
            pleiebehov = mapOf(
                helePerioden to Pleiebehov.PROSENT_100
            ),
            søktUttak = listOf(
                helePeriodenSøktUttak
            ),
            tilsynsperioder = mapOf(
                helePerioden to Prosent(9)
            ).somTilsynperioder(),
            arbeid = mapOf(
                arbeidsforhold1 to mapOf(helePerioden to ArbeidsforholdPeriodeInfo(FULL_DAG, INGENTING))
            ).somArbeid(),
            behandlingUUID = nesteBehandlingUUID()

        )

        val uttaksplan = UttakTjeneste.uttaksplan(grunnlag)

        assertThat(uttaksplan.perioder).hasSize(5)
        sjekkOppfylt(
            uttaksplan,
            listOf(
                LukketPeriode("2020-01-01/2020-01-03"),
                LukketPeriode("2020-01-06/2020-01-10"),
                LukketPeriode("2020-01-13/2020-01-17"),
                LukketPeriode("2020-01-20/2020-01-24"),
                LukketPeriode("2020-01-27/2020-01-31")
            ),
            HUNDRE_PROSENT,
            mapOf(arbeidsforhold1 to HUNDRE_PROSENT),
            Årsak.FULL_DEKNING,
            OverseEtablertTilsynÅrsak.FOR_LAVT
        )
    }

    @Test
    internal fun `En uttaksperiode med overlappende tilsynsperiode så skal periodene som overlapper med beredskap og nattevåk ikke få redusert grad`() {
        val perioden = LukketPeriode("2020-01-01/2020-01-20")
        val grunnlag = RegelGrunnlag(
            saksnummer = nesteSaksnummer(),
            søker = Søker(
                aktørId = aktørIdSøker
            ),
            barn = Barn(
                aktørId = aktørIdBarn
            ),
            pleiebehov = mapOf(
                perioden to Pleiebehov.PROSENT_100
            ),
            søktUttak = listOf(
                SøktUttak(perioden)
            ),
            tilsynsperioder = mapOf(
                perioden to Prosent(60)
            ).somTilsynperioder(),
            arbeid = mapOf(
                arbeidsforhold1 to mapOf(perioden to ArbeidsforholdPeriodeInfo(FULL_DAG, INGENTING))
            ).somArbeid(),
            behandlingUUID = nesteBehandlingUUID(),
            beredskapsperioder = mapOf(LukketPeriode("2020-01-05/2020-01-12") to Utfall.OPPFYLT),
            nattevåksperioder = mapOf(LukketPeriode("2020-01-08/2020-01-15") to Utfall.OPPFYLT)

        )

        val uttaksplan = UttakTjeneste.uttaksplan(grunnlag)

        assertThat(uttaksplan.perioder).hasSize(6)
        sjekkOppfylt(
            uttaksplan,
            LukketPeriode("2020-01-01/2020-01-03"),
            Prosent(40),
            mapOf(arbeidsforhold1 to Prosent(40)),
            Årsak.GRADERT_MOT_TILSYN
        )
        sjekkOppfylt(
            uttaksplan,
            LukketPeriode("2020-01-06/2020-01-07"),
            HUNDRE_PROSENT,
            mapOf(arbeidsforhold1 to HUNDRE_PROSENT),
            Årsak.FULL_DEKNING,
            OverseEtablertTilsynÅrsak.BEREDSKAP
        )
        sjekkOppfylt(
            uttaksplan,
            LukketPeriode("2020-01-08/2020-01-10"),
            HUNDRE_PROSENT,
            mapOf(arbeidsforhold1 to HUNDRE_PROSENT),
            Årsak.FULL_DEKNING,
            OverseEtablertTilsynÅrsak.NATTEVÅK_OG_BEREDSKAP
        )
        sjekkOppfylt(
            uttaksplan,
            LukketPeriode("2020-01-13/2020-01-15"),
            HUNDRE_PROSENT,
            mapOf(arbeidsforhold1 to HUNDRE_PROSENT),
            Årsak.FULL_DEKNING,
            OverseEtablertTilsynÅrsak.NATTEVÅK
        )
        sjekkOppfylt(
            uttaksplan,
            LukketPeriode("2020-01-16/2020-01-17"),
            Prosent(40),
            mapOf(arbeidsforhold1 to Prosent(40)),
            Årsak.GRADERT_MOT_TILSYN
        )
        sjekkOppfylt(
            uttaksplan,
            LukketPeriode("2020-01-20/2020-01-20"),
            Prosent(40),
            mapOf(arbeidsforhold1 to Prosent(40)),
            Årsak.GRADERT_MOT_TILSYN
        )
    }


    @Test
    internal fun `En uttaksperiode med overlappende arbeidsperiode skal føre til redusert grad på uttaksperiode`() {
        val grunnlag = RegelGrunnlag(
            saksnummer = nesteSaksnummer(),
            søker = Søker(
                aktørId = aktørIdSøker
            ),
            barn = Barn(
                aktørId = aktørIdBarn
            ),
            pleiebehov = mapOf(
                helePerioden to Pleiebehov.PROSENT_100
            ),
            søktUttak = listOf(
                helePeriodenSøktUttak
            ),
            arbeid = mapOf(
                arbeidsforhold1 to mapOf(helePerioden to ArbeidsforholdPeriodeInfo(FULL_DAG, FULL_DAG.prosent(75)))
            ).somArbeid(),
            behandlingUUID = nesteBehandlingUUID()
        )

        val uttaksplan = UttakTjeneste.uttaksplan(grunnlag)

        assertThat(uttaksplan.perioder).hasSize(5)
        sjekkOppfylt(
            uttaksplan,
            listOf(
                LukketPeriode("2020-01-01/2020-01-03"),
                LukketPeriode("2020-01-06/2020-01-10"),
                LukketPeriode("2020-01-13/2020-01-17"),
                LukketPeriode("2020-01-20/2020-01-24"),
                LukketPeriode("2020-01-27/2020-01-31")
            ),
            Prosent(25),
            mapOf(arbeidsforhold1 to Prosent(25)),
            Årsak.AVKORTET_MOT_INNTEKT
        )
    }

    @Test
    internal fun `En uttaksperiode med overlappende arbeidsperiode og uttak på annen part skal føre til redusert grad på uttaksperiode`() {
        val grunnlag = RegelGrunnlag(
            saksnummer = nesteSaksnummer(),
            søker = Søker(
                aktørId = aktørIdSøker
            ),
            barn = Barn(
                aktørId = aktørIdBarn
            ),
            pleiebehov = mapOf(
                helePerioden to Pleiebehov.PROSENT_100
            ),
            søktUttak = listOf(
                helePeriodenSøktUttak
            ),
            andrePartersUttaksplanPerBehandling = mapOf(
                nesteBehandlingUUID() to Uttaksplan(
                    perioder = mapOf(
                        helePerioden to UttaksperiodeInfo.oppfylt(
                            kildeBehandlingUUID = nesteBehandlingUUID().toString(),
                            uttaksgrad = Prosent(40),
                            uttaksgradUtenReduksjonGrunnetInntektsgradering = Prosent(40),
                            uttaksgradMedReduksjonGrunnetInntektsgradering = null,
                            utbetalingsgrader = mapOf(arbeidsforhold1 to Prosent(40)).somUtbetalingsgrader(),
                            søkersTapteArbeidstid = Prosent(40),
                            oppgittTilsyn = null,
                            årsak = Årsak.AVKORTET_MOT_INNTEKT, knekkpunktTyper = setOf(),
                            pleiebehov = Pleiebehov.PROSENT_100.prosent,
                            annenPart = AnnenPart.ALENE,
                            nattevåk = null,
                            beredskap = null,
                            utenlandsopphold = Utenlandsopphold(null, UtenlandsoppholdÅrsak.INGEN)
                        )
                    ),
                    trukketUttak = listOf()
                )
            ),
            arbeid = mapOf(
                arbeidsforhold1 to mapOf(helePerioden to ArbeidsforholdPeriodeInfo(FULL_DAG, FULL_DAG.prosent(75)))
            ).somArbeid(),
            behandlingUUID = nesteBehandlingUUID()
        )

        val uttaksplan = UttakTjeneste.uttaksplan(grunnlag)

        assertThat(uttaksplan.perioder).hasSize(5)
        sjekkOppfylt(
            uttaksplan,
            listOf(
                LukketPeriode("2020-01-01/2020-01-03"),
                LukketPeriode("2020-01-06/2020-01-10"),
                LukketPeriode("2020-01-13/2020-01-17"),
                LukketPeriode("2020-01-20/2020-01-24"),
                LukketPeriode("2020-01-27/2020-01-31")
            ),
            Prosent(25),
            mapOf(arbeidsforhold1 to Prosent(25)), Årsak.AVKORTET_MOT_INNTEKT
        )
    }

    @Test
    internal fun `En uttaksperiode med tilsyn og uttak på annen part skal overstyres av søkers etablerte tilsyn`() {
        val annenPartsBehandlingUUID = nesteBehandlingUUID()
        val grunnlag = RegelGrunnlag(
            saksnummer = nesteSaksnummer(),
            behandlingUUID = nesteBehandlingUUID(),
            søker = Søker(
                aktørId = aktørIdSøker
            ),
            barn = Barn(
                aktørId = aktørIdBarn
            ),
            pleiebehov = mapOf(
                helePerioden to Pleiebehov.PROSENT_200
            ),
            søktUttak = listOf(
                helePeriodenSøktUttak
            ),
            andrePartersUttaksplanPerBehandling = mapOf(
                annenPartsBehandlingUUID to Uttaksplan(
                    perioder = mapOf(
                        helePerioden to UttaksperiodeInfo.oppfylt(
                            uttaksgrad = Prosent(60),
                            uttaksgradUtenReduksjonGrunnetInntektsgradering = Prosent(60),
                            uttaksgradMedReduksjonGrunnetInntektsgradering = null,
                            utbetalingsgrader = mapOf(arbeidsforhold1 to Prosent(40)).somUtbetalingsgrader(),
                            årsak = Årsak.GRADERT_MOT_TILSYN,
                            knekkpunktTyper = setOf(),
                            graderingMotTilsyn = GraderingMotTilsyn(
                                etablertTilsyn = Prosent(40),
                                overseEtablertTilsynÅrsak = null,
                                andreSøkeresTilsyn = NULL_PROSENT,
                                andreSøkeresTilsynReberegnet = false,
                                tilgjengeligForSøker = Prosent(60)
                            ),
                            annenPart = AnnenPart.ALENE,
                            kildeBehandlingUUID = annenPartsBehandlingUUID.toString(),
                            pleiebehov = HUNDRE_PROSENT,
                            søkersTapteArbeidstid = Prosent(40),
                            oppgittTilsyn = null,
                            nattevåk = null,
                            beredskap = null,
                            utenlandsopphold = Utenlandsopphold(null, UtenlandsoppholdÅrsak.INGEN)
                        )
                    ),
                    trukketUttak = listOf()
                )
            ),
            arbeid = mapOf(
                arbeidsforhold1 to mapOf(helePerioden to ArbeidsforholdPeriodeInfo(FULL_DAG, FULL_DAG.prosent(30)))
            ).somArbeid(),
            tilsynsperioder = mapOf(
                helePerioden to Prosent(30)
            ).somTilsynperioder(),
            kravprioritetForBehandlinger = mapOf(helePerioden to listOf(annenPartsBehandlingUUID))
        )

        val uttaksplan = UttakTjeneste.uttaksplan(grunnlag)

        assertThat(uttaksplan.perioder).hasSize(5)
        sjekkOppfylt(
            uttaksplan,
            listOf(
                LukketPeriode("2020-01-01/2020-01-03"),
                LukketPeriode("2020-01-06/2020-01-10"),
                LukketPeriode("2020-01-13/2020-01-17"),
                LukketPeriode("2020-01-20/2020-01-24"),
                LukketPeriode("2020-01-27/2020-01-31")
            ),
            Prosent(70),
            mapOf(arbeidsforhold1 to Prosent(70)),
            Årsak.AVKORTET_MOT_INNTEKT
        )
    }

    @Test
    internal fun `En uttaksperiode med tilsyn og uttak på annen part som tilsammen er over 80 prosent skal føre til avslag`() {
        val annenPartsBehandlingUUID = nesteBehandlingUUID()
        val behandlingUUID = nesteBehandlingUUID()
        val grunnlag = RegelGrunnlag(
            saksnummer = nesteSaksnummer(),
            søker = Søker(
                aktørId = aktørIdSøker
            ),
            barn = Barn(
                aktørId = aktørIdBarn
            ),
            pleiebehov = mapOf(
                helePerioden to Pleiebehov.PROSENT_100
            ),
            søktUttak = listOf(
                helePeriodenSøktUttak
            ),
            andrePartersUttaksplanPerBehandling = mapOf(
                annenPartsBehandlingUUID to Uttaksplan(
                    perioder = mapOf(
                        helePerioden to UttaksperiodeInfo.oppfylt(
                            kildeBehandlingUUID = annenPartsBehandlingUUID.toString(),
                            uttaksgrad = Prosent(40),
                            uttaksgradUtenReduksjonGrunnetInntektsgradering = Prosent(40),
                            uttaksgradMedReduksjonGrunnetInntektsgradering = null,
                            utbetalingsgrader = mapOf(arbeidsforhold1 to Prosent(40)).somUtbetalingsgrader(),
                            søkersTapteArbeidstid = Prosent(40),
                            oppgittTilsyn = null,
                            årsak = Årsak.AVKORTET_MOT_INNTEKT,
                            pleiebehov = Pleiebehov.PROSENT_100.prosent,
                            knekkpunktTyper = setOf(),
                            annenPart = AnnenPart.ALENE,
                            nattevåk = null,
                            beredskap = null,
                            utenlandsopphold = Utenlandsopphold(null, UtenlandsoppholdÅrsak.INGEN)
                        )
                    ),
                    trukketUttak = listOf()
                )
            ),
            tilsynsperioder = mapOf(
                helePerioden to Prosent(45)
            ).somTilsynperioder(),
            behandlingUUID = behandlingUUID,
            arbeid = listOf(
                Arbeid(
                    Arbeidsforhold(type = "FL"),
                    mapOf(helePerioden to ArbeidsforholdPeriodeInfo(FULL_DAG, INGENTING))
                )
            ),
            kravprioritetForBehandlinger = mapOf(helePerioden to listOf(annenPartsBehandlingUUID, behandlingUUID))

        )

        val uttaksplan = UttakTjeneste.uttaksplan(grunnlag)

        assertThat(uttaksplan.perioder).hasSize(5)
        sjekkIkkeOppfylt(
            uttaksplan,
            listOf(
                LukketPeriode("2020-01-01/2020-01-03"),
                LukketPeriode("2020-01-06/2020-01-10"),
                LukketPeriode("2020-01-13/2020-01-17"),
                LukketPeriode("2020-01-20/2020-01-24"),
                LukketPeriode("2020-01-27/2020-01-31")
            ),
            setOf(Årsak.FOR_LAV_REST_PGA_ETABLERT_TILSYN_OG_ANDRE_SØKERE)
        )
    }

    @Test
    internal fun `En uttaksperiode med mer arbeid enn tilsyn, så skal perioden graderes mot arbeid`() {
        val grunnlag = RegelGrunnlag(
            saksnummer = nesteSaksnummer(),
            behandlingUUID = nesteBehandlingUUID(),
            søker = Søker(
                aktørId = aktørIdSøker
            ),
            barn = Barn(
                aktørId = aktørIdBarn
            ),
            pleiebehov = mapOf(
                helePerioden to Pleiebehov.PROSENT_100
            ),
            søktUttak = listOf(
                helePeriodenSøktUttak
            ),
            arbeid = mapOf(
                arbeidsforhold1 to mapOf(helePerioden to ArbeidsforholdPeriodeInfo(FULL_DAG, FULL_DAG.prosent(65)))
            ).somArbeid(),
            tilsynsperioder = mapOf(
                helePerioden to Prosent(30)
            ).somTilsynperioder()
        )

        val uttaksplan = UttakTjeneste.uttaksplan(grunnlag)

        assertThat(uttaksplan.perioder).hasSize(5)
        sjekkOppfylt(
            uttaksplan,
            listOf(
                LukketPeriode("2020-01-01/2020-01-03"),
                LukketPeriode("2020-01-06/2020-01-10"),
                LukketPeriode("2020-01-13/2020-01-17"),
                LukketPeriode("2020-01-20/2020-01-24"),
                LukketPeriode("2020-01-27/2020-01-31")
            ),
            Prosent(35),
            mapOf(arbeidsforhold1 to Prosent(35)),
            Årsak.AVKORTET_MOT_INNTEKT
        )
    }

    @Test
    internal fun `En uttaksperiode med mer tilsyn enn arbeid, så skal perioden graderes mot tilsyn`() {
        val grunnlag = RegelGrunnlag(
            saksnummer = nesteSaksnummer(),
            behandlingUUID = nesteBehandlingUUID(),
            søker = Søker(
                aktørId = aktørIdSøker
            ),
            barn = Barn(
                aktørId = aktørIdBarn
            ),
            pleiebehov = mapOf(
                helePerioden to Pleiebehov.PROSENT_100
            ),
            søktUttak = listOf(
                helePeriodenSøktUttak
            ),
            arbeid = mapOf(
                arbeidsforhold1 to mapOf(helePerioden to ArbeidsforholdPeriodeInfo(FULL_DAG, FULL_DAG.prosent(60)))
            ).somArbeid(),
            tilsynsperioder = mapOf(
                helePerioden to Prosent(70)
            ).somTilsynperioder()
        )

        val uttaksplan = UttakTjeneste.uttaksplan(grunnlag)

        assertThat(uttaksplan.perioder).hasSize(5)
        sjekkOppfylt(
            uttaksplan,
            listOf(
                LukketPeriode("2020-01-01/2020-01-03"),
                LukketPeriode("2020-01-06/2020-01-10"),
                LukketPeriode("2020-01-13/2020-01-17"),
                LukketPeriode("2020-01-20/2020-01-24"),
                LukketPeriode("2020-01-27/2020-01-31")
            ),
            Prosent(30),
            mapOf(arbeidsforhold1 to Prosent(30)),
            Årsak.GRADERT_MOT_TILSYN
        )
    }

    @Test
    internal fun `En uttaksperiode med gradering i en deltidsjobb`() {
        val grunnlag = RegelGrunnlag(
            saksnummer = nesteSaksnummer(),
            søker = Søker(
                aktørId = aktørIdSøker
            ),
            barn = Barn(
                aktørId = aktørIdBarn
            ),
            pleiebehov = mapOf(
                helePerioden to Pleiebehov.PROSENT_100
            ),
            søktUttak = listOf(
                helePeriodenSøktUttak
            ),
            arbeid = mapOf(
                arbeidsforhold1 to mapOf(
                    helePerioden to ArbeidsforholdPeriodeInfo(
                        FULL_DAG.dividedBy(2),
                        FULL_DAG.prosent(25)
                    )
                )
            ).somArbeid(),
            behandlingUUID = nesteBehandlingUUID()
        )

        val uttaksplan = UttakTjeneste.uttaksplan(grunnlag)

        assertThat(uttaksplan.perioder).hasSize(5)
        sjekkOppfylt(
            uttaksplan,
            listOf(
                LukketPeriode("2020-01-01/2020-01-03"),
                LukketPeriode("2020-01-06/2020-01-10"),
                LukketPeriode("2020-01-13/2020-01-17"),
                LukketPeriode("2020-01-20/2020-01-24"),
                LukketPeriode("2020-01-27/2020-01-31")
            ),
            Prosent(50),
            mapOf(arbeidsforhold1 to Prosent(50)),
            Årsak.AVKORTET_MOT_INNTEKT
        )
    }

    @Test
    internal fun `En uttaksperioder med tre arbeidsforhold som skal vurderes til gradering mot arbeid`() {
        val enUke = LukketPeriode(LocalDate.of(2020, Month.JANUARY, 1), LocalDate.of(2020, Month.JANUARY, 7))
        val grunnlag = RegelGrunnlag(
            saksnummer = nesteSaksnummer(),
            behandlingUUID = nesteBehandlingUUID(),
            søker = Søker(
                aktørId = aktørIdSøker
            ),
            barn = Barn(
                aktørId = aktørIdBarn
            ),
            pleiebehov = mapOf(
                enUke to Pleiebehov.PROSENT_100
            ),
            søktUttak = listOf(
                SøktUttak(enUke)
            ),
            arbeid = mapOf(
                arbeidsforhold1 to mapOf(
                    enUke to ArbeidsforholdPeriodeInfo(
                        Duration.ofHours(3),
                        Duration.ZERO
                    )
                ), // 0 % arbeid
                arbeidsforhold2 to mapOf(
                    enUke to ArbeidsforholdPeriodeInfo(
                        Duration.ofHours(2),
                        Duration.ofHours(1)
                    )
                ), // 50 % arbeid
                arbeidsforhold3 to mapOf(
                    enUke to ArbeidsforholdPeriodeInfo(
                        Duration.ofHours(4),
                        Duration.ofHours(3)
                    )
                ), // 75 % arbeid
            ).somArbeid(),
            tilsynsperioder = mapOf(
                enUke to Prosent(40) // 40 % etabelert tilsyn
            ).somTilsynperioder()
        )

        val uttaksplan = UttakTjeneste.uttaksplan(grunnlag)

        assertThat(uttaksplan.perioder).hasSize(2)
        sjekkOppfylt(
            uttaksplan,
            listOf(
                LukketPeriode("2020-01-01/2020-01-03"),
                LukketPeriode("2020-01-06/2020-01-07")
            ),
            Prosent(56),
            mapOf(
                arbeidsforhold1 to HUNDRE_PROSENT,
                arbeidsforhold2 to Prosent(50),
                arbeidsforhold3 to Prosent(25),
            ),
            Årsak.AVKORTET_MOT_INNTEKT
        )

    }

    @Test
    internal fun `En søknadsperioder med forskjellige arbeidsprosenter skal graderes mot arbeid`() {
        val grunnlag = RegelGrunnlag(
            saksnummer = nesteSaksnummer(),
            søker = Søker(
                aktørId = aktørIdSøker
            ),
            barn = Barn(
                aktørId = aktørIdBarn
            ),
            pleiebehov = mapOf(
                helePerioden to Pleiebehov.PROSENT_100
            ),
            søktUttak = listOf(
                helePeriodenSøktUttak
            ),
            arbeid = mapOf(
                arbeidsforhold1 to mapOf(
                    LukketPeriode(
                        LocalDate.of(2020, Month.JANUARY, 1),
                        LocalDate.of(2020, Month.JANUARY, 9)
                    ) to ArbeidsforholdPeriodeInfo(jobberNormalt = FULL_DAG, jobberNå = FULL_DAG.prosent(90)),
                    LukketPeriode(
                        LocalDate.of(2020, Month.JANUARY, 10),
                        LocalDate.of(2020, Month.JANUARY, 19)
                    ) to ArbeidsforholdPeriodeInfo(jobberNormalt = FULL_DAG, jobberNå = FULL_DAG.prosent(80)),
                    LukketPeriode(
                        LocalDate.of(2020, Month.JANUARY, 20),
                        LocalDate.of(2020, Month.JANUARY, 31)
                    ) to ArbeidsforholdPeriodeInfo(jobberNormalt = FULL_DAG, jobberNå = FULL_DAG.prosent(70))
                )
            ).somArbeid(),
            behandlingUUID = nesteBehandlingUUID()
        )

        val uttaksplan = UttakTjeneste.uttaksplan(grunnlag)

        assertThat(uttaksplan.perioder).hasSize(6)
        sjekkIkkeOppfylt(
            uttaksplan,
            listOf(
                LukketPeriode("2020-01-01/2020-01-03"),
                LukketPeriode("2020-01-06/2020-01-09")
            ),
            setOf(Årsak.FOR_LAV_TAPT_ARBEIDSTID)
        )
        sjekkOppfylt(
            uttaksplan,
            listOf(
                LukketPeriode("2020-01-10/2020-01-10"),
                LukketPeriode("2020-01-13/2020-01-17")
            ),
            Prosent(20),
            mapOf(arbeidsforhold1 to Prosent(20)),
            Årsak.AVKORTET_MOT_INNTEKT
        )
        sjekkOppfylt(
            uttaksplan,
            listOf(
                LukketPeriode("2020-01-20/2020-01-24"),
                LukketPeriode("2020-01-27/2020-01-31")
            ),
            Prosent(30),
            mapOf(arbeidsforhold1 to Prosent(30)),
            Årsak.AVKORTET_MOT_INNTEKT
        )
    }

    @Test
    internal fun `En søknadsperioder med forskjellige arbeidsprosenter skal graderes mot arbeid og tilsyn`() {
        val grunnlag = RegelGrunnlag(
            saksnummer = nesteSaksnummer(),
            behandlingUUID = nesteBehandlingUUID(),
            søker = Søker(
                aktørId = aktørIdSøker
            ),
            barn = Barn(
                aktørId = aktørIdBarn
            ),
            pleiebehov = mapOf(
                helePerioden to Pleiebehov.PROSENT_100
            ),
            søktUttak = listOf(
                SøktUttak(helePerioden)
            ),
            arbeid = mapOf(
                arbeidsforhold1 to mapOf(
                    LukketPeriode(
                        LocalDate.of(2020, Month.JANUARY, 1),
                        LocalDate.of(2020, Month.JANUARY, 9)
                    ) to ArbeidsforholdPeriodeInfo(jobberNormalt = FULL_DAG, jobberNå = FULL_DAG.prosent(10)),
                    LukketPeriode(
                        LocalDate.of(2020, Month.JANUARY, 10),
                        LocalDate.of(2020, Month.JANUARY, 19)
                    ) to ArbeidsforholdPeriodeInfo(jobberNormalt = FULL_DAG, jobberNå = FULL_DAG.prosent(20)),
                    LukketPeriode(
                        LocalDate.of(2020, Month.JANUARY, 20),
                        LocalDate.of(2020, Month.JANUARY, 31)
                    ) to ArbeidsforholdPeriodeInfo(jobberNormalt = FULL_DAG, jobberNå = FULL_DAG.prosent(30))
                )
            ).somArbeid(),
            tilsynsperioder = mapOf(
                LukketPeriode(LocalDate.of(2020, Month.JANUARY, 25), LocalDate.of(2020, Month.JANUARY, 31)) to Prosent(
                    35
                )
            ).somTilsynperioder()
        )

        val uttaksplan = UttakTjeneste.uttaksplan(grunnlag)

        assertThat(uttaksplan.perioder).hasSize(6)
        sjekkOppfylt(
            uttaksplan,
            LukketPeriode(LocalDate.of(2020, Month.JANUARY, 1), LocalDate.of(2020, Month.JANUARY, 3)),
            Prosent(90),
            mapOf(arbeidsforhold1 to Prosent(90)),
            Årsak.AVKORTET_MOT_INNTEKT
        )
        sjekkOppfylt(
            uttaksplan,
            LukketPeriode(LocalDate.of(2020, Month.JANUARY, 6), LocalDate.of(2020, Month.JANUARY, 9)),
            Prosent(90),
            mapOf(arbeidsforhold1 to Prosent(90)),
            Årsak.AVKORTET_MOT_INNTEKT
        )
        sjekkOppfylt(
            uttaksplan,
            LukketPeriode(LocalDate.of(2020, Month.JANUARY, 10), LocalDate.of(2020, Month.JANUARY, 10)),
            Prosent(80),
            mapOf(arbeidsforhold1 to Prosent(80)),
            Årsak.AVKORTET_MOT_INNTEKT
        )
        sjekkOppfylt(
            uttaksplan,
            LukketPeriode(LocalDate.of(2020, Month.JANUARY, 13), LocalDate.of(2020, Month.JANUARY, 17)),
            Prosent(80),
            mapOf(arbeidsforhold1 to Prosent(80)),
            Årsak.AVKORTET_MOT_INNTEKT
        )
        sjekkOppfylt(
            uttaksplan,
            LukketPeriode(LocalDate.of(2020, Month.JANUARY, 20), LocalDate.of(2020, Month.JANUARY, 24)),
            Prosent(70),
            mapOf(arbeidsforhold1 to Prosent(70)),
            Årsak.AVKORTET_MOT_INNTEKT
        )
        sjekkOppfylt(
            uttaksplan,
            LukketPeriode(LocalDate.of(2020, Month.JANUARY, 27), LocalDate.of(2020, Month.JANUARY, 31)),
            Prosent(65),
            mapOf(arbeidsforhold1 to Prosent(65)),
            Årsak.GRADERT_MOT_TILSYN
        )
    }

    @Test
    internal fun `Livets sluttfase, En uttaksperiode med uttak på to andre parter som tilsammen er på 300 prosent skal ikke innvilges`() {
        val annenPartsBehandlingUUID = nesteBehandlingUUID()
        val tredjePartsBehandlingUUID = nesteBehandlingUUID()

        val grunnlag = RegelGrunnlag(
            saksnummer = nesteSaksnummer(),
            søker = Søker(
                aktørId = aktørIdSøker
            ),
            barn = Barn(
                aktørId = aktørIdBarn
            ),
            pleiebehov = mapOf(
                helePerioden to Pleiebehov.PROSENT_100
            ),
            søktUttak = listOf(
                helePeriodenSøktUttak
            ),
            andrePartersUttaksplanPerBehandling = mapOf(
                annenPartsBehandlingUUID to Uttaksplan(
                    perioder = mapOf(
                        helePerioden to UttaksperiodeInfo.oppfylt(
                            kildeBehandlingUUID = annenPartsBehandlingUUID.toString(),
                            uttaksgrad = Prosent(100),
                            uttaksgradUtenReduksjonGrunnetInntektsgradering = Prosent(100),
                            uttaksgradMedReduksjonGrunnetInntektsgradering = null,
                            utbetalingsgrader = mapOf(arbeidsforhold1 to Prosent(100)).somUtbetalingsgrader(),
                            søkersTapteArbeidstid = Prosent(100),
                            oppgittTilsyn = null,
                            årsak = Årsak.FULL_DEKNING,
                            pleiebehov = Pleiebehov.PROSENT_100.prosent,
                            knekkpunktTyper = setOf(),
                            annenPart = AnnenPart.ALENE,
                            nattevåk = null,
                            beredskap = null,
                            utenlandsopphold = Utenlandsopphold(null, UtenlandsoppholdÅrsak.INGEN)
                        )
                    ),
                    trukketUttak = listOf()
                ),
                tredjePartsBehandlingUUID to Uttaksplan(
                    perioder = mapOf(
                        helePerioden to UttaksperiodeInfo.oppfylt(
                            kildeBehandlingUUID = tredjePartsBehandlingUUID.toString(),
                            uttaksgrad = Prosent(100),
                            uttaksgradUtenReduksjonGrunnetInntektsgradering = Prosent(100),
                            uttaksgradMedReduksjonGrunnetInntektsgradering = null,
                            utbetalingsgrader = mapOf(arbeidsforhold1 to Prosent(100)).somUtbetalingsgrader(),
                            søkersTapteArbeidstid = Prosent(100),
                            oppgittTilsyn = null,
                            årsak = Årsak.FULL_DEKNING,
                            pleiebehov = Pleiebehov.PROSENT_100.prosent,
                            knekkpunktTyper = setOf(),
                            annenPart = AnnenPart.ALENE,
                            nattevåk = null,
                            beredskap = null,
                            utenlandsopphold = Utenlandsopphold(null, UtenlandsoppholdÅrsak.INGEN)
                        )
                    ),
                    trukketUttak = listOf()
                )
            ),
            tilsynsperioder = emptyMap(),
            behandlingUUID = nesteBehandlingUUID(),
            arbeid = mapOf(
                arbeidsforhold1 to mapOf(helePerioden to ArbeidsforholdPeriodeInfo(FULL_DAG, INGENTING))
            ).somArbeid(),
            kravprioritetForBehandlinger = mapOf(
                helePerioden to listOf(
                    annenPartsBehandlingUUID,
                    tredjePartsBehandlingUUID
                )
            )

        )


        val uttaksplan = UttakTjeneste.uttaksplan(grunnlag)

        assertThat(uttaksplan.perioder).hasSize(5)
        sjekkIkkeOppfylt(
            uttaksplan,
            listOf(
                LukketPeriode("2020-01-01/2020-01-03"),
                LukketPeriode("2020-01-06/2020-01-10"),
                LukketPeriode("2020-01-13/2020-01-17"),
                LukketPeriode("2020-01-20/2020-01-24"),
                LukketPeriode("2020-01-27/2020-01-31")
            ),
            setOf(Årsak.FOR_LAV_REST_PGA_ANDRE_SØKERE)
        )
    }

    @Test
    internal fun `Livets sluttfase hvor første søker tar 60% av en dag og andre søker får 40% og kvoteinfo gjenspeiler det`() {
        val søkersBehandlingUUID = nesteBehandlingUUID()
        val annenPartsBehandlingUUID = nesteBehandlingUUID()

        val perioden = LukketPeriode("2021-03-15/2021-03-15") // 1 full dag
        val helePeriodenSøktUttak = SøktUttak(perioden)

        val grunnlag = RegelGrunnlag(
            ytelseType = YtelseType.PLS,
            saksnummer = nesteSaksnummer(),
            søker = Søker(
                aktørId = aktørIdSøker
            ),
            barn = Barn(
                aktørId = aktørIdBarn
            ),
            pleiebehov = mapOf(
                perioden to Pleiebehov.PROSENT_100
            ),
            søktUttak = listOf(
                helePeriodenSøktUttak
            ),
            andrePartersUttaksplanPerBehandling = mapOf(
                annenPartsBehandlingUUID to Uttaksplan(
                    perioder = mapOf(
                        perioden to UttaksperiodeInfo.oppfylt(
                            kildeBehandlingUUID = annenPartsBehandlingUUID.toString(),
                            uttaksgrad = Prosent(60),
                            uttaksgradUtenReduksjonGrunnetInntektsgradering = Prosent(60),
                            uttaksgradMedReduksjonGrunnetInntektsgradering = null,
                            utbetalingsgrader = mapOf(arbeidsforhold1 to Prosent(100)).somUtbetalingsgrader(),
                            søkersTapteArbeidstid = Prosent(100),
                            oppgittTilsyn = null,
                            årsak = Årsak.FULL_DEKNING,
                            pleiebehov = Pleiebehov.PROSENT_100.prosent,
                            knekkpunktTyper = setOf(),
                            annenPart = AnnenPart.ALENE,
                            nattevåk = null,
                            beredskap = null,
                            utenlandsopphold = Utenlandsopphold(null, UtenlandsoppholdÅrsak.INGEN)
                        )
                    ),
                    trukketUttak = listOf()
                )
            ),
            tilsynsperioder = emptyMap(),
            behandlingUUID = søkersBehandlingUUID,
            arbeid = mapOf(
                arbeidsforhold1 to mapOf(
                    perioden to ArbeidsforholdPeriodeInfo(
                        jobberNormalt = Duration.ofHours(7).plusMinutes(30), jobberNå = Duration.ofHours(2)
                    )
                )
            ).somArbeid(),
            kravprioritetForBehandlinger = mapOf(perioden to listOf(annenPartsBehandlingUUID, søkersBehandlingUUID))
        )

        val uttaksplan = UttakTjeneste.uttaksplan(grunnlag)

        assertThat(uttaksplan.perioder).hasSize(1)
        assertThat(uttaksplan.kvoteInfo).isNotNull
        assertThat(uttaksplan.kvoteInfo!!.maxDato).isNull()
        assertThat(uttaksplan.kvoteInfo!!.totaltForbruktKvote).isEqualTo(BigDecimal.valueOf(1).setScale(2))

        sjekkOppfylt(
            uttaksplan,
            LukketPeriode(LocalDate.of(2021, Month.MARCH, 15), LocalDate.of(2021, Month.MARCH, 15)),
            Prosent(40),
            mapOf(arbeidsforhold1 to Prosent(40)),
            Årsak.GRADERT_MOT_TILSYN
        )
    }

    // TODO: Når TSFF-2118 er prodsatt, skal utfall blir IKKE_OPPFYLT
    @Test
    internal fun `Uttak med rett etter barns død skal ikke innvilges i ferie`() {
        val periodeFom = LocalDate.of(2020, Month.JANUARY, 1)
        val periodeTom = LocalDate.of(2020, Month.JANUARY, 31)
        val periode = LukketPeriode(periodeFom, periodeTom)
        val periodeSøktUttak = SøktUttak(periode)
        val lovbestemtFerie = LukketPeriode(
            LocalDate.of(2020, Month.JANUARY, 30),
            LocalDate.of(2020, Month.JANUARY, 31)
        )

        val grunnlag = RegelGrunnlag(
            saksnummer = nesteSaksnummer(),
            søker = Søker(
                aktørId = aktørIdSøker
            ),
            barn = Barn(
                aktørId = aktørIdBarn,
                dødsdato = periodeFom.minusWeeks(2),
                rettVedDød = RettVedDød.RETT_12_UKER
            ),
            pleiebehov = mapOf(
                periode to Pleiebehov.PROSENT_100
            ),
            lovbestemtFerie =listOf(
               lovbestemtFerie
            ),
            søktUttak = listOf(
               periodeSøktUttak
            ),
            tilsynsperioder = mapOf(
                periode to Prosent(20)
            ).somTilsynperioder(),
            arbeid = mapOf(
                arbeidsforhold1 to mapOf(periode to ArbeidsforholdPeriodeInfo(FULL_DAG, INGENTING))
            ).somArbeid(),
            behandlingUUID = nesteBehandlingUUID()
        )

        val uttaksplan = UttakTjeneste.uttaksplan(grunnlag)
        val feriePeriodeUttaksplan = uttaksplan.perioder.get(lovbestemtFerie)
        assertThat(feriePeriodeUttaksplan).isNotNull
        assertThat(feriePeriodeUttaksplan!!.utfall).isEqualTo(Utfall.OPPFYLT)
    }

}

private fun nesteSaksnummer(): Saksnummer = UUID.randomUUID().toString().takeLast(19)
private fun nesteBehandlingUUID() = UUID.randomUUID()
