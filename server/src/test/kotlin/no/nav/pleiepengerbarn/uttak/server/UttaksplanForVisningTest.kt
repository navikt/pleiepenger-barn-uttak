package no.nav.pleiepengerbarn.uttak.server

import no.nav.pleiepengerbarn.uttak.kontrakter.*
import no.nav.pleiepengerbarn.uttak.regler.UttakTjeneste
import no.nav.pleiepengerbarn.uttak.regler.domene.RegelGrunnlag
import no.nav.pleiepengerbarn.uttak.server.db.UttakRepository
import no.nav.pleiepengerbarn.uttak.testklient.*
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito.*
import org.springframework.http.HttpStatus
import org.springframework.test.util.ReflectionTestUtils
import java.time.Duration
import java.util.UUID

internal class UttaksplanForVisningTest {
    private val periode = LukketPeriode("2020-01-06/2020-01-10")
    private val aktivitetMed0Normalarbeidstid = Arbeidsforhold("FL")
    private val grunnlag = lagGrunnlag(
        søknadsperiode = periode,
        arbeid = listOf(
            Arbeid(ARBEIDSFORHOLD1, mapOf(periode to ArbeidsforholdPeriodeInfo(FULL_DAG, Duration.ZERO))),
            Arbeid(aktivitetMed0Normalarbeidstid, mapOf(periode to ArbeidsforholdPeriodeInfo(Duration.ZERO, Duration.ZERO)))
        ),
        pleiebehov = mapOf(periode to Pleiebehov.PROSENT_100)
    )
    private val repository = mock(UttakRepository::class.java)
    private val api = UttakplanApi().also { ReflectionTestUtils.setField(it, "uttakRepository", repository) }

    @Test
    fun `Simulering for visning beriker etter reglene uten å lagre eller endre endringsstatus`() {
        val simulert = api.simulerUttaksplanForVisning(grunnlag).body!!

        assertThat(simulert.perioder.values).allSatisfy { info ->
            assertThat(info.endringsstatus).isEqualTo(Endringsstatus.NY)
            assertThat(info.utbetalingsgrader.single { it.arbeidsforhold == aktivitetMed0Normalarbeidstid }.utbetalingsgrad)
                .isEqualByComparingTo(Prosent.ZERO)
        }
        verify(repository).hent(UUID.fromString(grunnlag.behandlingUUID))
        verifyNoMoreInteractions(repository)
    }

    @Test
    fun `Hent for visning bruker lagret plan og arbeidsgrunnlag fra kildebehandling`() {
        val uuid = UUID.fromString(grunnlag.behandlingUUID)
        val plan = beregnPlan()
        `when`(repository.hent(uuid)).thenReturn(plan)
        `when`(repository.hentArbeid(listOf(uuid))).thenReturn(mapOf(uuid to grunnlag.arbeid))

        val resultat = api.hentUttaksplanForVisning(grunnlag.behandlingUUID).body!!

        assertThat(resultat.perioder.values.first().utbetalingsgrader).hasSize(2)
        assertThat(plan.perioder.values.first().utbetalingsgrader).hasSize(1)
        assertThat(resultat.kvoteInfo).isEqualTo(plan.kvoteInfo)
        verify(repository).hentArbeid(listOf(uuid))
        verify(repository).hent(uuid)
        verifyNoMoreInteractions(repository)
    }

    @Test
    fun `Hent for visning henter alle unike kildebehandlinger i ett kall`() {
        val uuid = UUID.fromString(grunnlag.behandlingUUID)
        val annenUuid = UUID.randomUUID()
        val info = beregnPlan().perioder.getValue(periode)
        val plan = Uttaksplan(mapOf(
            LukketPeriode("2020-01-06/2020-01-07") to info,
            LukketPeriode("2020-01-08/2020-01-09") to info,
            LukketPeriode("2020-01-10/2020-01-10") to info.copy(kildeBehandlingUUID = annenUuid.toString())
        ))
        `when`(repository.hent(uuid)).thenReturn(plan)
        `when`(repository.hentArbeid(listOf(uuid, annenUuid))).thenReturn(
            mapOf(uuid to grunnlag.arbeid, annenUuid to grunnlag.arbeid))

        val resultat = api.hentUttaksplanForVisning(grunnlag.behandlingUUID).body!!

        assertThat(resultat.perioder.values).allSatisfy { assertThat(it.utbetalingsgrader).hasSize(2) }
        verify(repository).hent(uuid)
        verify(repository).hentArbeid(listOf(uuid, annenUuid))
        verifyNoMoreInteractions(repository)
    }

    @Test
    fun `Hent manglende plan for visning gir ingen innhold`() {
        assertThat(api.hentUttaksplanForVisning(UUID.randomUUID().toString()).statusCode).isEqualTo(HttpStatus.NO_CONTENT)
    }

    @Test
    fun `Simulering for visning bruker innsendt arbeid uten å hente grunnlag for forrige plan`() {
        val uuid = UUID.fromString(grunnlag.behandlingUUID)
        val plan = beregnPlan()
        `when`(repository.hent(uuid)).thenReturn(plan)

        val resultat = api.simulerUttaksplanForVisning(grunnlag).body!!

        assertThat(resultat.perioder.values.first().utbetalingsgrader).hasSize(2)
        assertThat(plan.perioder.values.first().utbetalingsgrader).hasSize(1)
        verify(repository).hent(uuid)
        verifyNoMoreInteractions(repository)
    }

    @Test
    fun `Simulering for visning beriker videreførte perioder med arbeid fra kildebehandlingen`() {
        val kildeUuid = UUID.randomUUID()
        val tidligerePeriode = LukketPeriode("2019-12-30/2020-01-03")
        val info = beregnPlan().perioder.getValue(periode).copy(kildeBehandlingUUID = kildeUuid.toString())
        val forrigePlan = Uttaksplan(mapOf(tidligerePeriode to info))
        val tidligereArbeid = grunnlag.arbeid.map { it.copy(perioder = mapOf(tidligerePeriode to it.perioder.getValue(periode))) }
        val uuid = UUID.fromString(grunnlag.behandlingUUID)
        `when`(repository.hent(uuid)).thenReturn(forrigePlan)
        `when`(repository.hentArbeid(listOf(kildeUuid))).thenReturn(mapOf(kildeUuid to tidligereArbeid))

        val resultat = api.simulerUttaksplanForVisning(grunnlag).body!!

        assertThat(resultat.perioder.getValue(tidligerePeriode).utbetalingsgrader).hasSize(2)
        assertThat(resultat.perioder.getValue(periode).utbetalingsgrader).hasSize(2)
        assertThat(forrigePlan.perioder.getValue(tidligerePeriode).utbetalingsgrader).hasSize(1)
        verify(repository).hent(uuid)
        verify(repository).hentArbeid(listOf(kildeUuid))
        verifyNoMoreInteractions(repository)
    }

    @Test
    fun `Aktiviteter for visning legges til etter avkorting mot en halv gjenstående kvotedag`() {
        val nyPeriode = LukketPeriode("2020-03-30/2020-03-31")
        val bruktPeriode = LukketPeriode("2020-01-06/2020-03-26")
        val halvDag = LukketPeriode("2020-03-27/2020-03-27")
        val info = beregnPlan().perioder.getValue(periode)
        val gammelPlan = Uttaksplan(mapOf(
            bruktPeriode to info,
            halvDag to info.copy(uttaksgrad = Prosent(50))
        ))
        val uuid = UUID.fromString(grunnlag.behandlingUUID)
        `when`(repository.hent(uuid)).thenReturn(gammelPlan)
        val nyttGrunnlag = grunnlag.copy(
            ytelseType = YtelseType.PLS,
            søktUttak = listOf(SøktUttak(nyPeriode)),
            pleiebehov = mapOf(nyPeriode to Pleiebehov.PROSENT_100),
            arbeid = grunnlag.arbeid.map { it.copy(perioder = mapOf(nyPeriode to it.perioder.getValue(periode))) },
            kravprioritetForBehandlinger = mapOf(LukketPeriode("2020-01-06/2020-03-27") to listOf(grunnlag.behandlingUUID))
        )

        val resultat = api.simulerUttaksplanForVisning(nyttGrunnlag).body!!

        val delvisOppfylt = resultat.perioder.getValue(LukketPeriode("2020-03-30/2020-03-30"))
        assertThat(delvisOppfylt.uttaksgrad).isEqualByComparingTo(Prosent(50))
        assertThat(delvisOppfylt.utbetalingsgrader.single { it.arbeidsforhold == aktivitetMed0Normalarbeidstid }.utbetalingsgrad)
            .isEqualByComparingTo(Prosent.ZERO)
        assertThat(resultat.kvoteInfo!!.totaltForbruktKvote).isEqualByComparingTo(Prosent(60))
    }

    @Test
    fun `Beriking bevarer eksisterende grader og knekker bare der visningsaktiviteten finnes`() {
        val plan = beregnPlan()
        val arbeidsperiode = LukketPeriode("2020-01-07/2020-01-08")
        val arbeid = listOf(Arbeid(aktivitetMed0Normalarbeidstid,
            mapOf(arbeidsperiode to ArbeidsforholdPeriodeInfo(Duration.ZERO, Duration.ofHours(2), true))))

        val resultat = UttaksplanForVisningMapper.berik(plan, mapOf(grunnlag.behandlingUUID to arbeid))

        assertThat(resultat.perioder.keys).containsExactlyInAnyOrder(
            LukketPeriode("2020-01-06/2020-01-06"), arbeidsperiode, LukketPeriode("2020-01-09/2020-01-10"))
        val info = resultat.perioder.getValue(arbeidsperiode)
        assertThat(info.utbetalingsgrader).containsAll(plan.perioder.getValue(periode).utbetalingsgrader)
        val visningsgrad = info.utbetalingsgrader.single { it.arbeidsforhold == aktivitetMed0Normalarbeidstid }
        assertThat(visningsgrad.faktiskArbeidstid).isEqualTo(Duration.ofHours(2))
        assertThat(visningsgrad.tilkommet).isTrue()
        val medEksisterendeGrad = plan.copy(perioder = mapOf(periode to plan.perioder.getValue(periode).copy(
            utbetalingsgrader = listOf(visningsgrad.copy(utbetalingsgrad = Prosent(50))))))
        assertThat(UttaksplanForVisningMapper.berik(medEksisterendeGrad, mapOf(grunnlag.behandlingUUID to arbeid)))
            .isEqualTo(medEksisterendeGrad)
    }

    private fun beregnPlan() = UttakTjeneste.uttaksplan(RegelGrunnlag(
        saksnummer = grunnlag.saksnummer,
        behandlingUUID = UUID.fromString(grunnlag.behandlingUUID),
        barn = grunnlag.barn,
        søker = grunnlag.søker,
        søktUttak = grunnlag.søktUttak,
        arbeid = grunnlag.arbeid,
        pleiebehov = grunnlag.pleiebehov
    ))
}
