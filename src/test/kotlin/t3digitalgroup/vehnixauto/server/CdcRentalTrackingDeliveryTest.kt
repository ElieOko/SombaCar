package t3digitalgroup.vehnixauto.server

import jakarta.servlet.http.HttpServletRequest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.springframework.http.HttpStatus
import org.springframework.messaging.simp.SimpMessagingTemplate
import org.springframework.web.server.ResponseStatusException
import t3digitalgroup.vehnixauto.server.app.admin.application.services.AdminService
import t3digitalgroup.vehnixauto.server.app.admin.infrastructure.controllers.AdminController
import t3digitalgroup.vehnixauto.server.app.car.application.services.CarImageService
import t3digitalgroup.vehnixauto.server.app.car.application.services.CarListingService
import t3digitalgroup.vehnixauto.server.app.car.domain.models.CarListing
import t3digitalgroup.vehnixauto.server.app.car.domain.models.request.AssignDriverRequest
import t3digitalgroup.vehnixauto.server.app.car.infrastructure.entities.CarListingEntity
import t3digitalgroup.vehnixauto.server.app.car.infrastructure.repositories.CarListingRepository
import t3digitalgroup.vehnixauto.server.app.delivery.application.services.PartDeliveryService
import t3digitalgroup.vehnixauto.server.app.delivery.domain.models.PartDeliveryCreate
import t3digitalgroup.vehnixauto.server.app.delivery.domain.models.PartDeliveryTrackingRequest
import t3digitalgroup.vehnixauto.server.app.delivery.infrastructure.controllers.PartDeliveryController
import t3digitalgroup.vehnixauto.server.app.delivery.infrastructure.entities.PartDeliveryEntity
import t3digitalgroup.vehnixauto.server.app.delivery.infrastructure.entities.PartDeliveryTrackingEventEntity
import t3digitalgroup.vehnixauto.server.app.delivery.infrastructure.repositories.PartDeliveryRepository
import t3digitalgroup.vehnixauto.server.app.delivery.infrastructure.repositories.PartDeliveryTrackingRepository
import t3digitalgroup.vehnixauto.server.app.message.application.services.SupportThreadService
import t3digitalgroup.vehnixauto.server.app.message.domain.models.SupportThread
import t3digitalgroup.vehnixauto.server.app.rental.application.services.RentalRequestService
import t3digitalgroup.vehnixauto.server.app.rental.domain.models.RentalQuoteRequest
import t3digitalgroup.vehnixauto.server.app.rental.domain.models.RentalRequestCreate
import t3digitalgroup.vehnixauto.server.app.rental.infrastructure.controllers.RentalRequestController
import t3digitalgroup.vehnixauto.server.app.rental.infrastructure.entities.RentalRequestEntity
import t3digitalgroup.vehnixauto.server.app.rental.infrastructure.repositories.RentalRequestRepository
import t3digitalgroup.vehnixauto.server.app.tools.infrastructure.entities.PartListingEntity
import t3digitalgroup.vehnixauto.server.app.tools.infrastructure.repositories.PartListingRepository
import t3digitalgroup.vehnixauto.server.app.tracking.application.services.TrackingEventBridge
import t3digitalgroup.vehnixauto.server.app.tracking.application.services.TrackingService
import t3digitalgroup.vehnixauto.server.app.tracking.domain.models.TrackingCarDTO
import t3digitalgroup.vehnixauto.server.app.tracking.domain.models.TrackingEventRequest
import t3digitalgroup.vehnixauto.server.app.tracking.domain.models.VehicleTrackingEvent
import t3digitalgroup.vehnixauto.server.app.tracking.infrastructure.controllers.TrackingController
import t3digitalgroup.vehnixauto.server.app.tracking.infrastructure.entities.VehicleTrackingEventEntity
import t3digitalgroup.vehnixauto.server.app.tracking.infrastructure.repositories.VehicleTrackingEventRepository
import t3digitalgroup.vehnixauto.server.app.user.domain.models.UserDto
import t3digitalgroup.vehnixauto.server.app.user.infrastructure.entities.UserEntity
import t3digitalgroup.vehnixauto.server.app.user.infrastructure.repositories.UserRepository
import t3digitalgroup.vehnixauto.server.security.AdminAuthorization
import t3digitalgroup.vehnixauto.server.security.Auth
import t3digitalgroup.vehnixauto.server.security.monitoring.SentryService
import t3digitalgroup.vehnixauto.server.utils.DeliveryStatus
import t3digitalgroup.vehnixauto.server.utils.ListingStatus
import t3digitalgroup.vehnixauto.server.utils.ListingType
import t3digitalgroup.vehnixauto.server.utils.RentalDurationUnit
import t3digitalgroup.vehnixauto.server.utils.RentalRequestStatus
import t3digitalgroup.vehnixauto.server.utils.VehicleKind
import t3digitalgroup.vehnixauto.server.utils.isPubliclyVisible
import java.time.LocalDate

class CdcRentalTrackingDeliveryTest {

    private val request = mock<HttpServletRequest>()
    private val sentry = mock<SentryService>()
    private val auth = mock<Auth>()
    private val adminAuthorization = AdminAuthorization(auth, apiTestMode = true)

    private val testUser = UserDto(
        userId = 1L,
        email = "client@vehnix.test",
        username = "@client",
        phone = "+243810000000",
        city = "Kinshasa",
        firstName = "Client",
        lastName = "Vehnix",
        isPremium = false,
        isCertified = false,
    )

    @Test
    fun `listing statuses from CDC remain publicly visible`() {
        assertTrue(ListingStatus.ACTIVE.isPubliclyVisible())
        assertTrue(ListingStatus.NEGOTIATING.isPubliclyVisible())
        assertTrue(ListingStatus.SOLD.isPubliclyVisible())
        assertTrue(ListingStatus.RENTED.isPubliclyVisible())
        assertEquals(false, ListingStatus.INACTIVE.isPubliclyVisible())
        assertEquals(false, ListingStatus.BANNED.isPubliclyVisible())
    }

    @Test
    fun `rental create rejects non rental listing`() = runTest {
        val carListingService = mock<CarListingService>()
        whenever(carListingService.findById(5L)).thenReturn(
            sampleCarListing(ListingType.SALE, ListingStatus.ACTIVE),
        )

        val service = RentalRequestService(
            repository = mock(),
            carListingService = carListingService,
            motoListingService = mock(),
            supportThreadService = mock(),
            userRepository = mock(),
        )

        val error = try {
            service.create(
                1L,
                RentalRequestCreate(
                    vehicleType = VehicleKind.CAR,
                    vehicleListingId = 5L,
                    startDate = LocalDate.of(2026, 12, 10),
                    endDate = LocalDate.of(2026, 12, 12),
                ),
            )
            null
        } catch (e: ResponseStatusException) {
            e
        }

        assertNotNull(error)
        assertEquals(HttpStatus.BAD_REQUEST, error!!.statusCode)
        assertEquals("Cette annonce n'est pas une location.", error.reason)
    }

    @Test
    fun `rental create rejects inverted dates`() = runTest {
        val service = RentalRequestService(mock(), mock(), mock(), mock(), mock())
        val error = try {
            service.create(
                1L,
                RentalRequestCreate(
                    vehicleType = VehicleKind.CAR,
                    vehicleListingId = 5L,
                    startDate = LocalDate.of(2026, 12, 12),
                    endDate = LocalDate.of(2026, 12, 10),
                ),
            )
            null
        } catch (e: ResponseStatusException) {
            e
        }
        assertEquals(HttpStatus.BAD_REQUEST, error!!.statusCode)
    }

    @Test
    fun `rental create opens support thread and stores pending request`() = runTest {
        val repository = mock<RentalRequestRepository>()
        val carListingService = mock<CarListingService>()
        val supportThreadService = mock<SupportThreadService>()
        whenever(carListingService.findById(8L)).thenReturn(
            sampleCarListing(ListingType.RENT, ListingStatus.ACTIVE).copy(driverUserId = 42L),
        )
        whenever(supportThreadService.openThread(any())).thenReturn(
            SupportThread(
                threadId = 77L,
                userId = 1L,
                subject = "location",
                partSought = "Location véhicule",
            ),
        )
        whenever(repository.save(any())).thenAnswer { invocation ->
            val entity = invocation.getArgument<RentalRequestEntity>(0)
            RentalRequestEntity(
                id = 100L,
                vehicleType = entity.vehicleType,
                vehicleListingId = entity.vehicleListingId,
                clientUserId = entity.clientUserId,
                driverUserId = entity.driverUserId,
                startDate = entity.startDate,
                endDate = entity.endDate,
                durationUnit = entity.durationUnit,
                durationValue = entity.durationValue,
                destinations = entity.destinations,
                plannedRoute = entity.plannedRoute,
                motive = entity.motive,
                additionalInfo = entity.additionalInfo,
                supportThreadId = entity.supportThreadId,
            )
        }

        val service = RentalRequestService(
            repository,
            carListingService,
            mock(),
            supportThreadService,
            mock(),
        )
        val created = service.create(
            1L,
            RentalRequestCreate(
                vehicleType = VehicleKind.CAR,
                vehicleListingId = 8L,
                startDate = LocalDate.of(2026, 12, 10),
                endDate = LocalDate.of(2026, 12, 13),
                durationUnit = RentalDurationUnit.DAYS,
                durationValue = 3,
                destinations = "Gombe, Limete",
                plannedRoute = "Boulevard du 30 Juin",
                motive = "Déplacement professionnel",
            ),
        )

        assertEquals(100L, created.id)
        assertEquals(RentalRequestStatus.PENDING, created.status)
        assertEquals(42L, created.driverUserId)
        assertEquals(77L, created.supportThreadId)
        assertEquals("Gombe, Limete", created.destinations)
    }

    @Test
    fun `rental quote stores payment link and optional driver`() = runTest {
        val repository = mock<RentalRequestRepository>()
        val userRepository = mock<UserRepository>()
        val pending = pendingRentalEntity()
        whenever(repository.findById(100L)).thenReturn(pending)
        whenever(userRepository.findById(9L)).thenReturn(UserEntity(userId = 9L, firstName = "Chauffeur", lastName = "Ok", city = "Kinshasa"))
        whenever(repository.save(any())).thenAnswer { it.getArgument(0) }

        val service = RentalRequestService(repository, mock(), mock(), mock(), userRepository)
        val quoted = service.updateQuote(
            100L,
            RentalQuoteRequest(
                quotedAmount = "120",
                devise = "USD",
                paymentLink = "https://pay.vehnixauto.com/r/100",
                paymentReference = "RENT-100",
                driverUserId = 9L,
                status = RentalRequestStatus.CONFIRMED,
            ),
        )

        assertEquals("120", quoted.quotedAmount)
        assertEquals("https://pay.vehnixauto.com/r/100", quoted.paymentLink)
        assertEquals(9L, quoted.driverUserId)
        assertEquals(RentalRequestStatus.CONFIRMED, quoted.status)
    }

    @Test
    fun `paid rental marks listing as rented`() = runTest {
        val repository = mock<RentalRequestRepository>()
        val carListingService = mock<CarListingService>()
        whenever(repository.findById(100L)).thenReturn(pendingRentalEntity())
        whenever(repository.save(any())).thenAnswer { it.getArgument(0) }
        whenever(carListingService.updateStatus(8L, ListingStatus.RENTED)).thenReturn(
            sampleCarListing(ListingType.RENT, ListingStatus.RENTED),
        )

        val service = RentalRequestService(repository, carListingService, mock(), mock(), mock())
        val updated = service.updateStatus(100L, RentalRequestStatus.PAID)

        assertEquals(RentalRequestStatus.PAID, updated.status)
        verify(carListingService).updateStatus(8L, ListingStatus.RENTED)
    }

    @Test
    fun `cancelled rental does not mark listing rented`() = runTest {
        val repository = mock<RentalRequestRepository>()
        val carListingService = mock<CarListingService>()
        whenever(repository.findById(100L)).thenReturn(pendingRentalEntity())
        whenever(repository.save(any())).thenAnswer { it.getArgument(0) }

        val service = RentalRequestService(repository, carListingService, mock(), mock(), mock())
        service.updateStatus(100L, RentalRequestStatus.CANCELLED)

        verify(carListingService, never()).updateStatus(any(), any())
    }

    @Test
    fun `rental mine endpoint requires auth`() = runTest {
        whenever(auth.user()).thenReturn(null)
        val controller = RentalRequestController(mock(), auth, adminAuthorization, sentry)
        val response = controller.mine(request, "v1")
        assertEquals(HttpStatus.UNAUTHORIZED, response.statusCode)
    }

    @Test
    fun `rental mine endpoint returns client requests`() = runTest {
        whenever(auth.user()).thenReturn(Pair(testUser, mutableListOf(false)))
        val service = mock<RentalRequestService>()
        whenever(service.findMine(1L)).thenReturn(emptyList())
        val controller = RentalRequestController(service, auth, adminAuthorization, sentry)
        val response = controller.mine(request, "v1")
        assertEquals(HttpStatus.OK, response.statusCode)
    }

    @Test
    fun `tracking normalizes standard tags and broadcasts event`() = runTest {
        val repository = mock<VehicleTrackingEventRepository>()
        val carListingRepository = mock<CarListingRepository>()
        val bridge = mock<TrackingEventBridge>()
        whenever(carListingRepository.findById(8L)).thenReturn(
            CarListingEntity(listingId = 8L, userId = 2L, carModelId = 3L, listingType = ListingType.RENT.name),
        )
        whenever(repository.save(any())).thenAnswer { invocation ->
            val entity = invocation.getArgument<VehicleTrackingEventEntity>(0)
            VehicleTrackingEventEntity(
                id = 1L,
                vehicleType = entity.vehicleType,
                vehicleId = entity.vehicleId,
                userId = entity.userId,
                driverUserId = entity.driverUserId,
                latitude = entity.latitude,
                longitude = entity.longitude,
                tag = entity.tag,
                isActive = entity.isActive,
                message = entity.message,
                rentalRequestId = entity.rentalRequestId,
            )
        }

        val service = TrackingService(repository, carListingRepository, mock(), bridge)
        val event = service.publish(
            1L,
            TrackingEventRequest(
                vehicleType = VehicleKind.CAR,
                vehicleId = 8L,
                latitude = -4.3276,
                longitude = 15.3136,
                tag = "EN_ROUTE",
                message = "Véhicule en circulation",
                rentalRequestId = 100L,
            ),
        )

        assertEquals("En route", event.tag)
        assertEquals(-4.3276, event.latitude)
        verify(bridge).broadcast(any())
    }

    @Test
    fun `tracking accepts french depart arrive and fin aliases`() = runTest {
        val repository = mock<VehicleTrackingEventRepository>()
        val carListingRepository = mock<CarListingRepository>()
        whenever(carListingRepository.findById(8L)).thenReturn(
            CarListingEntity(listingId = 8L, userId = 2L, carModelId = 3L),
        )
        whenever(repository.save(any())).thenAnswer { it.getArgument<VehicleTrackingEventEntity>(0) }
        val service = TrackingService(repository, carListingRepository, mock(), mock())

        assertEquals("Depart", service.publish(1L, trackingRequest("DÉPART")).tag)
        assertEquals("Arrive", service.publish(1L, trackingRequest("ARRIVÉE")).tag)
        assertEquals("Pause", service.publish(1L, trackingRequest("PAUSE")).tag)
        assertEquals("Fin", service.publish(1L, trackingRequest("END")).tag)
        assertEquals("Depart", service.publish(1L, trackingRequest(null)).tag)
    }

    @Test
    fun `tracking rejects incomplete coordinates`() = runTest {
        val service = TrackingService(mock(), mock(), mock(), mock())
        val error = try {
            service.publish(
                1L,
                TrackingEventRequest(
                    vehicleType = VehicleKind.CAR,
                    vehicleId = 8L,
                    latitude = -4.32,
                    longitude = null,
                    message = "position incomplète",
                ),
            )
            null
        } catch (e: ResponseStatusException) {
            e
        }
        assertEquals(HttpStatus.BAD_REQUEST, error!!.statusCode)
    }

    @Test
    fun `tracking car endpoint persists carId`() = runTest {
        val repository = mock<VehicleTrackingEventRepository>()
        val carListingRepository = mock<CarListingRepository>()
        whenever(carListingRepository.findById(8L)).thenReturn(
            CarListingEntity(listingId = 8L, userId = 2L, carModelId = 3L),
        )
        whenever(repository.save(any())).thenAnswer { invocation ->
            val entity = invocation.getArgument<VehicleTrackingEventEntity>(0)
            VehicleTrackingEventEntity(
                id = 3L,
                vehicleType = entity.vehicleType,
                vehicleId = entity.vehicleId,
                userId = entity.userId,
                latitude = entity.latitude,
                longitude = entity.longitude,
                tag = entity.tag,
                message = entity.message,
            )
        }
        val service = TrackingService(repository, carListingRepository, mock(), mock())
        val dto = service.publishCar(
            1L,
            TrackingCarDTO(
                carId = 8L,
                latitude = -4.3,
                longitude = 15.3,
                tag = "Depart",
                message = "Départ Gombe",
            ),
        )
        assertEquals(8L, dto.carId)
        assertEquals("Depart", dto.tag)
    }

    @Test
    fun `tracking latest and rental history endpoints respond`() = runTest {
        val service = mock<TrackingService>()
        whenever(service.latest(VehicleKind.CAR, 8L)).thenReturn(
            VehicleTrackingEvent(
                id = 1L,
                vehicleType = VehicleKind.CAR,
                vehicleId = 8L,
                latitude = -4.3,
                longitude = 15.3,
                tag = "En route",
                message = "ok",
            ),
        )
        whenever(service.historyByRental(100L)).thenReturn(emptyList())
        val controller = TrackingController(service, auth, adminAuthorization, sentry)

        val latest = controller.adminLatest(request, "v1", VehicleKind.CAR, 8L)
        val rentalHistory = controller.byRental(request, "v1", 100L)

        assertEquals(HttpStatus.OK, latest.statusCode)
        assertEquals(HttpStatus.OK, rentalHistory.statusCode)
    }

    @Test
    fun `delivery create copies seller from part listing`() = runTest {
        val repository = mock<PartDeliveryRepository>()
        val partListingRepository = mock<PartListingRepository>()
        whenever(partListingRepository.findById(50L)).thenReturn(
            PartListingEntity(partListingId = 50L, userId = 7L, name = "Filtre à huile"),
        )
        whenever(repository.save(any())).thenAnswer { invocation ->
            val entity = invocation.getArgument<PartDeliveryEntity>(0)
            PartDeliveryEntity(
                id = 20L,
                partListingId = entity.partListingId,
                buyerUserId = entity.buyerUserId,
                sellerUserId = entity.sellerUserId,
                deliveryAddress = entity.deliveryAddress,
                city = entity.city,
                latitude = entity.latitude,
                longitude = entity.longitude,
            )
        }

        val service = PartDeliveryService(repository, mock(), partListingRepository, mock(), mock())
        val delivery = service.create(
            1L,
            PartDeliveryCreate(
                partListingId = 50L,
                deliveryAddress = "12 Avenue Kasa-Vubu",
                city = "Kinshasa",
                latitude = -4.3276,
                longitude = 15.3136,
            ),
        )

        assertEquals(20L, delivery.id)
        assertEquals(7L, delivery.sellerUserId)
        assertEquals(DeliveryStatus.PENDING, delivery.status)
    }

    @Test
    fun `delivery assign courier then tracking switches to in transit`() = runTest {
        val repository = mock<PartDeliveryRepository>()
        val trackingRepository = mock<PartDeliveryTrackingRepository>()
        val userRepository = mock<UserRepository>()
        val messagingTemplate = mock<SimpMessagingTemplate>()
        val assigned = PartDeliveryEntity(
            id = 20L,
            buyerUserId = 1L,
            deliveryAddress = "Gombe",
            status = DeliveryStatus.ASSIGNED.name,
            courierUserId = 11L,
        )
        whenever(repository.findById(20L)).thenReturn(assigned)
        whenever(userRepository.findById(11L)).thenReturn(
            UserEntity(userId = 11L, firstName = "Livreur", lastName = "Ok", city = "Kinshasa"),
        )
        whenever(repository.save(any())).thenAnswer { it.getArgument(0) }
        whenever(trackingRepository.save(any())).thenAnswer { invocation ->
            val entity = invocation.getArgument<PartDeliveryTrackingEventEntity>(0)
            PartDeliveryTrackingEventEntity(
                id = 1L,
                deliveryId = entity.deliveryId,
                userId = entity.userId,
                latitude = entity.latitude,
                longitude = entity.longitude,
                tag = entity.tag,
                message = entity.message,
            )
        }

        val service = PartDeliveryService(repository, trackingRepository, mock(), userRepository, messagingTemplate)
        val assignedDelivery = service.assignCourier(20L, 11L)
        assertEquals(DeliveryStatus.ASSIGNED, assignedDelivery.status)

        val event = service.track(
            20L,
            11L,
            PartDeliveryTrackingRequest(
                latitude = -4.33,
                longitude = 15.31,
                tag = "Depart",
                message = "Colis chargé",
            ),
        )
        assertEquals("Depart", event.tag)
        assertEquals(DeliveryStatus.IN_TRANSIT.name, assigned.status)
        verify(messagingTemplate).convertAndSend(org.mockito.kotlin.eq("/topic/tracking/delivery/20"), any<Any>())
    }

    @Test
    fun `delivery mine endpoint requires auth`() = runTest {
        whenever(auth.user()).thenReturn(null)
        val controller = PartDeliveryController(mock(), auth, adminAuthorization, sentry)
        val response = controller.mine(request, "v1")
        assertEquals(HttpStatus.UNAUTHORIZED, response.statusCode)
    }

    @Test
    fun `delivery admin list endpoint responds`() = runTest {
        val service = mock<PartDeliveryService>()
        whenever(service.findAll(DeliveryStatus.PENDING)).thenReturn(emptyList())
        val controller = PartDeliveryController(service, auth, adminAuthorization, sentry)
        val response = controller.adminAll(request, "v1", DeliveryStatus.PENDING)
        assertEquals(HttpStatus.OK, response.statusCode)
    }

    @Test
    fun `admin assign driver and mark negotiating endpoints respond`() = runTest {
        val adminService = mock<AdminService>()
        whenever(adminService.assignCarDriver(8L, AssignDriverRequest(driverUserId = 9L, withDriver = true)))
            .thenReturn(sampleCarListing(ListingType.RENT, ListingStatus.ACTIVE).copy(driverUserId = 9L, withDriver = true))
        whenever(adminService.markCarNegotiating(8L)).thenReturn(
            sampleCarListing(ListingType.RENT, ListingStatus.NEGOTIATING),
        )
        whenever(adminService.markCarSold(8L)).thenReturn(
            sampleCarListing(ListingType.SALE, ListingStatus.SOLD),
        )

        val controller = AdminController(adminService, adminAuthorization, sentry)
        val assigned = controller.assignCarDriver(request, "v1", 8L, AssignDriverRequest(9L, true))
        val negotiating = controller.markCarNegotiating(request, "v1", 8L)
        val sold = controller.markCarSold(request, "v1", 8L)

        assertEquals(HttpStatus.OK, assigned.statusCode)
        assertEquals(HttpStatus.OK, negotiating.statusCode)
        assertEquals(HttpStatus.OK, sold.statusCode)
    }

    @Test
    fun `assign driver is refused on sale listing`() = runTest {
        val listingRepository = mock<CarListingRepository>()
        whenever(listingRepository.findById(8L)).thenReturn(
            CarListingEntity(listingId = 8L, userId = 2L, carModelId = 3L, listingType = ListingType.SALE.name),
        )
        val service = CarListingService(listingRepository, mock(), mock(), mock(), mock())
        val error = try {
            service.assignDriver(8L, AssignDriverRequest(driverUserId = 9L))
            null
        } catch (e: ResponseStatusException) {
            e
        }
        assertEquals(HttpStatus.BAD_REQUEST, error!!.statusCode)
        assertEquals("Le chauffeur ne s'applique qu'aux annonces de location.", error.reason)
    }

    @Test
    fun `assign driver can be completed later by clearing then setting`() = runTest {
        val listingRepository = mock<CarListingRepository>()
        val userRepository = mock<UserRepository>()
        val carImageService = mock<CarImageService>()
        val entity = CarListingEntity(
            listingId = 8L,
            userId = 2L,
            carModelId = 3L,
            listingType = ListingType.RENT.name,
            withDriver = true,
        )
        whenever(listingRepository.findById(8L)).thenReturn(entity)
        whenever(listingRepository.save(any())).thenAnswer { it.getArgument(0) }
        whenever(userRepository.findById(9L)).thenReturn(
            UserEntity(userId = 9L, firstName = "Jean", lastName = "Driver", city = "Kinshasa"),
        )
        whenever(userRepository.findByUserIdIn(any())).thenReturn(flowOf())
        whenever(carImageService.findCarIdIn(any())).thenReturn(flowOf())

        val service = CarListingService(listingRepository, mock(), carImageService, mock(), userRepository)
        val withoutDriver = service.assignDriver(8L, AssignDriverRequest(driverUserId = null, withDriver = true))
        assertNull(withoutDriver.driverUserId)
        assertTrue(withoutDriver.withDriver)

        val withDriver = service.assignDriver(8L, AssignDriverRequest(driverUserId = 9L))
        assertEquals(9L, withDriver.driverUserId)
        assertTrue(withDriver.withDriver)
    }

    private fun sampleCarListing(type: ListingType, status: ListingStatus) = CarListing(
        listingId = 8L,
        userId = 2L,
        carModelId = 3L,
        listingType = type.name,
        year = 2021,
        isElectric = false,
        mileageKm = 12_000,
        condition = "USED",
        rentPricePerDay = "40",
        withDriver = true,
        driverUserId = 42L,
        rentalAvailable = true,
        status = status.name,
    )

    private fun pendingRentalEntity() = RentalRequestEntity(
        id = 100L,
        vehicleType = VehicleKind.CAR.name,
        vehicleListingId = 8L,
        clientUserId = 1L,
        driverUserId = 42L,
        startDate = LocalDate.of(2026, 12, 10),
        endDate = LocalDate.of(2026, 12, 13),
        status = RentalRequestStatus.PENDING.name,
    )

    private fun trackingRequest(tag: String?) = TrackingEventRequest(
        vehicleType = VehicleKind.CAR,
        vehicleId = 8L,
        latitude = -4.32,
        longitude = 15.31,
        tag = tag,
        message = "point",
    )
}
