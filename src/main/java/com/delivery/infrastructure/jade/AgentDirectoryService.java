
package com.delivery.infrastructure.jade;

import com.delivery.domain.enums.AgentType;
import jade.core.AID;
import jade.core.Agent;
import jade.domain.DFService;
import jade.domain.FIPAAgentManagement.DFAgentDescription;
import jade.domain.FIPAAgentManagement.ServiceDescription;
import jade.domain.FIPAAgentManagement.SearchConstraints;
import jade.domain.FIPAException;

import java.util.ArrayList;
import java.util.List;

/**
 * Сервис взаимодействия агентов с Directory Facilitator.
 *
 * Предоставляет регистрацию, поиск и удаление
 * записей об агентах в JADE DF.
 */
public class AgentDirectoryService {

    /**
     * Регистрирует агента в Directory Facilitator.
     *
     * @param agent агент, который регистрируется
     * @param type тип предоставляемого агентом сервиса
     * @throws FIPAException если регистрация завершилась ошибкой
     */
    public void register(Agent agent, AgentType type)
            throws FIPAException {

        DFAgentDescription description = new DFAgentDescription();
        description.setName(agent.getAID());

        ServiceDescription service = new ServiceDescription();
        service.setType(type.getServiceType());
        service.setName(type.name().toLowerCase());

        description.addServices(service);

        DFService.register(agent, description);

        System.out.println(
                "[DF] Registered agent: " + agent.getLocalName()
                        + " | service: " + type.getServiceType()
        );
    }

    /**
     * Ищет агентов, предоставляющих указанный тип сервиса.
     *
     * @param requester агент, выполняющий поиск
     * @param type тип требуемого сервиса
     * @return список идентификаторов найденных агентов
     * @throws FIPAException если поиск завершился ошибкой
     */
    public List<AID> search(Agent requester, AgentType type)
            throws FIPAException {

        DFAgentDescription template = new DFAgentDescription();

        ServiceDescription serviceTemplate = new ServiceDescription();
        serviceTemplate.setType(type.getServiceType());

        template.addServices(serviceTemplate);

        SearchConstraints constraints = new SearchConstraints();
        constraints.setMaxResults(-1L);
        DFAgentDescription[] results = DFService.search(requester, template, constraints);

        List<AID> agents = new ArrayList<>();

        for (DFAgentDescription result : results) {
            agents.add(result.getName());
        }

        return agents;
    }

    /**
     * Удаляет регистрацию агента из Directory Facilitator.
     *
     * @param agent агент, регистрация которого удаляется
     * @throws FIPAException если удаление завершилось ошибкой
     */
    public void deregister(Agent agent) throws FIPAException {
        DFService.deregister(agent);

        System.out.println(
                "[DF] Deregistered agent: " + agent.getLocalName()
        );
    }
}
