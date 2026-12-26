import Foundation
import Network

@MainActor
final class HubDiscoveryService: ObservableObject {
    @Published var discoveredHubs: [DiscoveredHub] = []
    @Published var isSearching: Bool = false

    private var browser: NWBrowser?
    private nonisolated let queue = DispatchQueue(label: "com.photohub.ios.bonjour")

    func start() {
        guard browser == nil else { return }

        let descriptor = NWBrowser.Descriptor.bonjour(type: "_photohub._tcp", domain: nil)
        let parameters = NWParameters()
        parameters.includePeerToPeer = true

        let newBrowser = NWBrowser(for: descriptor, using: parameters)
        newBrowser.stateUpdateHandler = { [weak self] state in
            Task { @MainActor in
                switch state {
                case .ready:
                    self?.isSearching = true
                case .failed, .cancelled:
                    self?.isSearching = false
                default:
                    break
                }
            }
        }

        newBrowser.browseResultsChangedHandler = { [weak self] results, _ in
            guard let self else { return }
            for result in results {
                if case let .service(name, type, domain, _) = result.endpoint {
                    self.resolveService(name: name, type: type, domain: domain)
                }
            }
            let activeNames = Set(results.compactMap { result -> String? in
                if case let .service(name, _, _, _) = result.endpoint {
                    return name.replacingOccurrences(of: "PhotoHub-", with: "")
                }
                return nil
            })
            Task { @MainActor in
                self.discoveredHubs.removeAll { !activeNames.contains($0.name) }
            }
        }

        newBrowser.start(queue: queue)
        browser = newBrowser
        isSearching = true
    }

    func stop() {
        browser?.cancel()
        browser = nil
        isSearching = false
    }

    private nonisolated func resolveService(name: String, type: String, domain: String) {
        let endpoint = NWEndpoint.service(name: name, type: type, domain: domain, interface: nil)
        let params = NWParameters.tcp
        params.requiredInterfaceType = .wifi
        let connection = NWConnection(to: endpoint, using: params)

        connection.stateUpdateHandler = { [weak self] state in
            switch state {
            case .ready:
                if let remote = connection.currentPath?.remoteEndpoint,
                   case let .hostPort(host, port) = remote {
                    let cleanHost = Self.cleanHostString(host)
                    let cleanName = name.replacingOccurrences(of: "PhotoHub-", with: "")
                    let hub = DiscoveredHub(
                        id: "\(cleanHost):\(port.rawValue)",
                        name: cleanName,
                        host: cleanHost,
                        port: Int(port.rawValue)
                    )
                    Task { @MainActor in
                        guard let self else { return }
                        if let idx = self.discoveredHubs.firstIndex(where: { $0.id == hub.id }) {
                            self.discoveredHubs[idx] = hub
                        } else {
                            self.discoveredHubs.append(hub)
                        }
                    }
                }
                connection.cancel()
            case .failed, .cancelled:
                connection.cancel()
            default:
                break
            }
        }

        connection.start(queue: queue)
        queue.asyncAfter(deadline: .now() + 3.0) {
            if connection.state != .cancelled {
                connection.cancel()
            }
        }
    }

    private nonisolated static func cleanHostString(_ host: NWEndpoint.Host) -> String {
        switch host {
        case .ipv4(let addr):
            return "\(addr)".components(separatedBy: "%").first ?? "\(addr)"
        case .ipv6(let addr):
            return "\(addr)".components(separatedBy: "%").first ?? "\(addr)"
        case .name(let name, _):
            return name
        @unknown default:
            return "\(host)"
        }
    }
}
